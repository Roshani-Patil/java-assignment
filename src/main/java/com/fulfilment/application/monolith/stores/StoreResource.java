package com.fulfilment.application.monolith.stores;

import com.fulfilment.application.monolith.common.InputRules;
import com.fulfilment.application.monolith.fulfilment.FulfilmentService;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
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
 * REST API for stores: {@code /store}.
 *
 * <p>Store changes are mirrored to a legacy system. To make sure the legacy system only ever sees
 * data that is really stored, the resource does not call it directly: it fires a {@link
 * StoreChangedEvent}, which {@link LegacyStoreSyncObserver} handles after a successful commit.
 */
@Path("store")
@ApplicationScoped
@Produces("application/json")
@Consumes("application/json")
public class StoreResource {

  /**
   * Store changes are published as events and synced to the legacy system by {@link
   * LegacyStoreSyncObserver} only after the transaction commits.
   */
  @Inject Event<StoreChangedEvent> storeChanged;

  @Inject FulfilmentService fulfilmentService;

  private static final Logger LOGGER = Logger.getLogger(StoreResource.class);


  /** Body for PATCH: every field is optional, only the ones sent are changed. */
  public static class StorePatch {
    public String name;
    public Integer quantityProductsInStock;
  }

  /** All stores, sorted by name. */
  @GET
  public List<Store> get() {
    return Store.listAll(Sort.by("name"));
  }

  /** One store; 404 if the id does not exist. */
  @GET
  @Path("{id}")
  public Store getSingle(Long id) {
    return findOr404(id);
  }

  /**
   * Creates a store (201). It is sent to the legacy system only after the transaction commits. 422
   * for invalid input or a client-chosen id, 409 if the name is taken.
   */
  @POST
  @Transactional
  public Response create(Store store) {
    if (store == null) {
      throw new WebApplicationException("Request body is required.", 400);
    }
    if (store.id != null) {
      throw new WebApplicationException("Id was invalidly set on request.", 422);
    }
    validateName(store.name);
    validateQuantity(store.quantityProductsInStock);
    ensureNameIsUnique(store.name, null);

    store.persist();

    storeChanged.fire(StoreChangedEvent.created(store));
    LOGGER.infof(
        "Store created: id=%d name=%s quantity=%d", store.id, InputRules.forLog(store.name), store.quantityProductsInStock);

    return Response.ok(store).status(201).build();
  }

  /**
   * Replaces name and quantity of a store; both are required. The saved state is sent to the
   * legacy system after commit.
   */
  @PUT
  @Path("{id}")
  @Transactional
  public Store update(Long id, Store updatedStore) {
    if (updatedStore == null) {
      throw new WebApplicationException("Request body is required.", 400);
    }
    validateName(updatedStore.name);
    validateQuantity(updatedStore.quantityProductsInStock);

    Store entity = findOr404(id);
    ensureNameIsUnique(updatedStore.name, id);

    entity.name = updatedStore.name;
    entity.quantityProductsInStock = updatedStore.quantityProductsInStock;

    storeChanged.fire(StoreChangedEvent.updated(entity));
    LOGGER.infof(
        "Store updated: id=%d name=%s quantity=%d", entity.id, InputRules.forLog(entity.name), entity.quantityProductsInStock);

    return entity;
  }

  /**
   * Changes only the fields present in the body ({@link StorePatch}); at least one is required.
   * The whole saved store is sent to the legacy system after commit.
   */
  @PATCH
  @Path("{id}")
  @Transactional
  public Store patch(Long id, StorePatch patch) {
    if (patch == null || (patch.name == null && patch.quantityProductsInStock == null)) {
      throw new WebApplicationException(
          "At least one of 'name' or 'quantityProductsInStock' must be set on request.", 422);
    }
    if (patch.name != null) {
      validateName(patch.name);
    }
    if (patch.quantityProductsInStock != null) {
      validateQuantity(patch.quantityProductsInStock);
    }

    Store entity = findOr404(id);

    if (patch.name != null) {
      ensureNameIsUnique(patch.name, id);
      entity.name = patch.name;
    }
    if (patch.quantityProductsInStock != null) {
      entity.quantityProductsInStock = patch.quantityProductsInStock;
    }

    storeChanged.fire(StoreChangedEvent.updated(entity));
    LOGGER.infof(
        "Store updated: id=%d name=%s quantity=%d", entity.id, InputRules.forLog(entity.name), entity.quantityProductsInStock);

    return entity;
  }

  /**
   * Deletes a store. If fulfilment links still use it, nothing is deleted unless the caller
   * decides: {@code ?reassignTo=<store id>} moves the links to another store, {@code ?unlink=true}
   * removes them. Without a decision the answer is 409 listing the links and the candidate stores.
   */
  @DELETE
  @Path("{id}")
  @Transactional
  public Response delete(
      Long id, @QueryParam("reassignTo") Long reassignTo, @QueryParam("unlink") Boolean unlink) {
    Store entity = findOr404(id);
    // Asks first (409) if the store still has fulfilment links and no decision was given
    fulfilmentService.prepareStoreDeletion(
        id, reassignTo, Boolean.TRUE.equals(unlink), "/store/" + id);
    entity.delete();
    LOGGER.infof("Store deleted: id=%d name=%s", id, InputRules.forLog(entity.name));
    return Response.status(204).build();
  }

  private Store findOr404(Long id) {
    Store entity = Store.findById(id);
    if (entity == null) {
      throw new WebApplicationException("Store with id of " + id + " does not exist.", 404);
    }
    return entity;
  }

  private void validateName(String name) {
    if (name == null || name.isBlank()) {
      throw new WebApplicationException("Store Name was not set on request.", 422);
    }
    if (name.length() > 40) {
      throw new WebApplicationException("Store Name must be at most 40 characters.", 422);
    }
    if (InputRules.hasControlCharacters(name)) {
      throw new WebApplicationException(
          "Store Name must not contain line breaks or other control characters.", 422);
    }
  }

  private void validateQuantity(int quantity) {
    if (quantity < 0) {
      throw new WebApplicationException("quantityProductsInStock cannot be negative.", 422);
    }
  }

  private void ensureNameIsUnique(String name, Long currentId) {
    Store existing = Store.find("name", name).firstResult();
    if (existing != null && !existing.id.equals(currentId)) {
      throw new WebApplicationException("Store with name '" + name + "' already exists.", 409);
    }
  }
}
