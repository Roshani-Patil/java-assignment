package com.fulfilment.application.monolith.products;

import com.fulfilment.application.monolith.common.InputRules;
import com.fulfilment.application.monolith.fulfilment.FulfilmentService;
import io.quarkus.panache.common.Sort;
import java.math.BigDecimal;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import java.util.List;
import org.jboss.logging.Logger;

/**
 * REST API for products: {@code /product}.
 *
 * <p>Validation answers 422 (missing or invalid fields), 409 (name already used) and 404 (unknown
 * id). Deleting a product that still has fulfilment links asks first (409 with the choices), see
 * {@link #delete(Long, Long, Boolean)}.
 */
@Path("product")
@ApplicationScoped
@Produces("application/json")
@Consumes("application/json")
public class ProductResource {

  /** Largest value the price column (numeric(10,2)) can hold. */
  static final BigDecimal MAX_PRICE = new BigDecimal("99999999.99");

  @Inject ProductRepository productRepository;

  @Inject FulfilmentService fulfilmentService;

  private static final Logger LOGGER = Logger.getLogger(ProductResource.class);


  /** All products, sorted by name. */
  @GET
  public List<Product> get() {
    return productRepository.listAll(Sort.by("name"));
  }

  /** One product; 404 if the id does not exist. */
  @GET
  @Path("{id}")
  public Product getSingle(Long id) {
    Product entity = productRepository.findById(id);
    if (entity == null) {
      throw new WebApplicationException("Product with id of " + id + " does not exist.", 404);
    }
    return entity;
  }

  /**
   * Creates a product and answers 201 with it. The id is assigned by the database: sending one is
   * rejected with 422. A name that is already used answers 409.
   */
  @POST
  @Transactional
  public Response create(Product product) {
    if (product == null) {
      throw new WebApplicationException("Request body is required.", 400);
    }
    if (product.id != null) {
      throw new WebApplicationException("Id was invalidly set on request.", 422);
    }
    validate(product);
    ensureNameIsUnique(product.name, null);

    productRepository.persist(product);
    LOGGER.infof("Product created: id=%d name=%s stock=%d", product.id, InputRules.forLog(product.name), product.stock);
    return Response.ok(product).status(201).build();
  }

  /**
   * Replaces every field of a product (fields left out of the body are cleared). 404 if the id does
   * not exist, 409 if the new name belongs to another product.
   */
  @PUT
  @Path("{id}")
  @Transactional
  public Product update(Long id, Product product) {
    if (product == null) {
      throw new WebApplicationException("Request body is required.", 400);
    }
    validate(product);

    Product entity = productRepository.findById(id);

    if (entity == null) {
      throw new WebApplicationException("Product with id of " + id + " does not exist.", 404);
    }
    ensureNameIsUnique(product.name, id);

    entity.name = product.name;
    entity.description = product.description;
    entity.price = product.price;
    entity.stock = product.stock;

    productRepository.persist(entity);
    LOGGER.infof("Product updated: id=%d name=%s stock=%d", entity.id, InputRules.forLog(entity.name), entity.stock);

    return entity;
  }

  /**
   * Deletes a product. If fulfilment links still use it, nothing is deleted unless the caller
   * decides: {@code ?reassignTo=<product id>} moves the links to another product, {@code
   * ?unlink=true} removes them. Without a decision the answer is 409 listing the affected links and
   * the candidate products.
   */
  @DELETE
  @Path("{id}")
  @Transactional
  public Response delete(
      Long id, @QueryParam("reassignTo") Long reassignTo, @QueryParam("unlink") Boolean unlink) {
    Product entity = productRepository.findById(id);
    if (entity == null) {
      throw new WebApplicationException("Product with id of " + id + " does not exist.", 404);
    }
    // Asks first (409) if the product still has fulfilment links and no decision was given
    fulfilmentService.prepareProductDeletion(
        id, reassignTo, Boolean.TRUE.equals(unlink), "/product/" + id);
    productRepository.delete(entity);
    LOGGER.infof("Product deleted: id=%d name=%s", id, InputRules.forLog(entity.name));
    return Response.status(204).build();
  }

  private void validate(Product product) {
    if (product.name == null || product.name.isBlank()) {
      throw new WebApplicationException("Product Name was not set on request.", 422);
    }
    if (product.name.length() > 40) {
      throw new WebApplicationException("Product Name must be at most 40 characters.", 422);
    }
    if (InputRules.hasControlCharacters(product.name)) {
      throw new WebApplicationException(
          "Product Name must not contain line breaks or other control characters.", 422);
    }
    if (product.description != null && product.description.length() > 255) {
      throw new WebApplicationException("Product description must be at most 255 characters.", 422);
    }
    if (product.stock < 0) {
      throw new WebApplicationException("Product stock cannot be negative.", 422);
    }
    if (product.price != null) {
      if (product.price.signum() < 0) {
        throw new WebApplicationException("Product price cannot be negative.", 422);
      }
      // the column is numeric(10,2): reject instead of failing (500) or silently rounding
      if (product.price.stripTrailingZeros().scale() > 2) {
        throw new WebApplicationException("Product price can have at most 2 decimals.", 422);
      }
      if (product.price.compareTo(MAX_PRICE) > 0) {
        throw new WebApplicationException("Product price must be at most " + MAX_PRICE + ".", 422);
      }
    }
  }

  private void ensureNameIsUnique(String name, Long currentId) {
    Product existing = productRepository.find("name", name).firstResult();
    if (existing != null && !existing.id.equals(currentId)) {
      throw new WebApplicationException("Product with name '" + name + "' already exists.", 409);
    }
  }
}
