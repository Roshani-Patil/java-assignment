package com.fulfilment.application.monolith.fulfilment;

import static com.fulfilment.application.monolith.fulfilment.FulfilmentRules.MAX_PRODUCTS_PER_WAREHOUSE;
import static com.fulfilment.application.monolith.fulfilment.FulfilmentRules.MAX_WAREHOUSES_PER_PRODUCT_PER_STORE;
import static com.fulfilment.application.monolith.fulfilment.FulfilmentRules.MAX_WAREHOUSES_PER_STORE;
import org.jboss.logging.Logger;

import com.fulfilment.application.monolith.fulfilment.FulfilmentDtos.FulfilmentResponse;
import com.fulfilment.application.monolith.products.Product;
import com.fulfilment.application.monolith.products.ProductRepository;
import com.fulfilment.application.monolith.stores.Store;
import com.fulfilment.application.monolith.warehouses.domain.WarehouseException;
import com.fulfilment.application.monolith.warehouses.domain.models.FulfilmentLink;
import com.fulfilment.application.monolith.warehouses.domain.ports.WarehouseFulfilments;
import com.fulfilment.application.monolith.warehouses.domain.ports.WarehouseLocks;
import com.fulfilment.application.monolith.warehouses.domain.ports.WarehouseStore;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.time.LocalDateTime;
import java.util.ArrayList;
import io.quarkus.panache.common.Sort;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Creates, lists, deletes and moves fulfilment links, enforcing the three bonus rules.
 *
 * <p><b>Concurrency:</b> every change locks the warehouse code(s) first and then the affected
 * store(s), in the order documented on {@link WarehouseLocks}, before reading the counts. Changes
 * are then applied, flushed, and the rules are re-counted on the resulting data; a violation throws
 * and the whole transaction is rolled back.
 */
@ApplicationScoped
public class FulfilmentService implements WarehouseFulfilments {

  @Inject FulfilmentRepository fulfilmentRepository;
  @Inject ProductRepository productRepository;
  @Inject WarehouseStore warehouseStore;
  @Inject WarehouseLocks warehouseLocks;

  private static final Logger LOGGER = Logger.getLogger(FulfilmentService.class);

  // ---------------------------------------------------------------- REST operations

  public List<FulfilmentResponse> list(Long storeId, Long productId, String warehouseCode) {
    List<String> where = new ArrayList<>();
    List<Object> params = new ArrayList<>();
    if (storeId != null) {
      params.add(storeId);
      where.add("f.store.id = ?" + params.size());
    }
    if (productId != null) {
      params.add(productId);
      where.add("f.product.id = ?" + params.size());
    }
    if (warehouseCode != null && !warehouseCode.isBlank()) {
      params.add(warehouseCode);
      where.add("f.warehouseBusinessUnitCode = ?" + params.size());
    }
    return fulfilmentRepository.findWithDetails(String.join(" and ", where), params.toArray())
        .stream()
        .map(FulfilmentResponse::of)
        .toList();
  }

  public FulfilmentResponse get(Long id) {
    return fulfilmentRepository.findWithDetails("f.id = ?1", id).stream()
        .findFirst()
        .map(FulfilmentResponse::of)
        .orElseThrow(() -> notFound(id));
  }

  @Transactional
  public FulfilmentResponse create(Long storeId, Long productId, String warehouseCode) {
    if (storeId == null || productId == null || warehouseCode == null || warehouseCode.isBlank()) {
      throw new FulfilmentException(
          "storeId, productId and warehouseBusinessUnitCode are required.", 422);
    }

    // Lock order: warehouse code, product, store (see WarehouseLocks). Read only after locking.
    warehouseLocks.lockBusinessUnitCode(warehouseCode);
    warehouseLocks.lockProduct(productId);
    warehouseLocks.lockStore(storeId);

    Store store = Store.findById(storeId);
    if (store == null) {
      throw new FulfilmentException("Store with id of " + storeId + " does not exist.", 404);
    }
    Product product = productRepository.findById(productId);
    if (product == null) {
      throw new FulfilmentException("Product with id of " + productId + " does not exist.", 404);
    }
    if (warehouseStore.findByBusinessUnitCode(warehouseCode) == null) {
      throw new FulfilmentException(
          "No active warehouse with business unit code '" + warehouseCode + "'.", 404);
    }
    if (fulfilmentRepository.exists(storeId, productId, warehouseCode)) {
      throw new FulfilmentException(
          "Warehouse "
              + warehouseCode
              + " already fulfils product "
              + product.name
              + " for store "
              + store.name
              + ".",
          409);
    }

    Fulfilment fulfilment = new Fulfilment();
    fulfilment.store = store;
    fulfilment.product = product;
    fulfilment.warehouseBusinessUnitCode = warehouseCode;
    fulfilment.createdAt = LocalDateTime.now();
    fulfilmentRepository.persist(fulfilment);
    fulfilmentRepository.flush();

    verifyStoreProduct(store, product);
    verifyStore(store);
    verifyWarehouse(warehouseCode);

    LOGGER.infof(
        "Fulfilment link created: id=%d store=%d product=%d warehouse=%s",
        fulfilment.id, storeId, productId, warehouseCode);
    return FulfilmentResponse.of(fulfilment);
  }

  @Transactional
  public void delete(Long id) {
    // Removing a link can only lower the counts, so no rule check and no lock is needed.
    if (!fulfilmentRepository.deleteById(id)) {
      throw notFound(id);
    }
    LOGGER.infof("Fulfilment link deleted: id=%d", id);
  }

  // ---------------------------------------------------------------- moving links between stores

  /** Result of moving links: how many were moved, how many merged into existing ones. */
  public record MoveResult(int moved, int merged, List<FulfilmentResponse> targetLinks) {}

  /**
   * Moves every link of store {@code fromStoreId} to store {@code toStoreId} (same products, same
   * warehouses). A link the target store already has is merged. All rules are checked on the
   * result; on a violation nothing changes.
   */
  @Transactional
  public MoveResult moveStoreLinks(Long fromStoreId, Long toStoreId) {
    if (fromStoreId == null || toStoreId == null) {
      throw new FulfilmentException("fromStoreId and toStoreId are required.", 422);
    }
    if (fromStoreId.equals(toStoreId)) {
      throw new FulfilmentException("fromStoreId and toStoreId must be different stores.", 422);
    }
    // Only store locks are needed: products and warehouses of the links do not change, so the
    // per-warehouse product count (rule 3) cannot grow. Ascending order: deadlock-free.
    lockStoresInOrder(fromStoreId, toStoreId);
    requireStore(fromStoreId, 404);
    Store target = requireStore(toStoreId, 404);

    List<Fulfilment> links = fulfilmentRepository.findWithDetails("f.store.id = ?1", fromStoreId);
    int merged = 0;
    for (Fulfilment link : links) {
      if (fulfilmentRepository.exists(toStoreId, link.product.id, link.warehouseBusinessUnitCode)) {
        fulfilmentRepository.delete(link);
        merged++;
      } else {
        link.store = target;
      }
    }
    fulfilmentRepository.flush();

    for (Fulfilment link : links) {
      verifyStoreProduct(target, link.product);
    }
    verifyStore(target);

    LOGGER.infof(
        "Fulfilment links of store %d moved to store %d: %d moved, %d merged",
        fromStoreId, toStoreId, links.size() - merged, merged);
    return new MoveResult(
        links.size() - merged, merged, list(toStoreId, null, null));
  }

  /**
   * Called by {@code DELETE /store/{id}} inside its transaction, before the store row is deleted.
   * With links and no decision it refuses and asks; otherwise it moves or removes the links.
   */
  @Transactional(Transactional.TxType.MANDATORY)
  public void prepareStoreDeletion(Long storeId, Long reassignTo, boolean unlink, String path) {
    validateDecision(storeId, reassignTo, unlink);
    if (reassignTo != null) {
      lockStoresInOrder(storeId, reassignTo);
      requireStore(reassignTo, 400);
    } else {
      warehouseLocks.lockStore(storeId);
    }

    List<FulfilmentResponse> links = list(storeId, null, null);
    if (links.isEmpty()) {
      return;
    }
    if (reassignTo != null) {
      moveStoreLinks(storeId, reassignTo);
    } else if (unlink) {
      long removed = fulfilmentRepository.delete("store.id", storeId);
      LOGGER.infof("Store %d deletion: %d fulfilment link(s) removed", storeId, removed);
    } else {
      List<Map<String, Object>> candidates =
          Store.<Store>listAll(Sort.by("name")).stream()
              .filter(s -> !s.id.equals(storeId))
              .map(s -> Map.<String, Object>of("id", s.id, "name", s.name))
              .toList();
      throw new DecisionRequiredException(
          "Store "
              + links.get(0).storeName()
              + " still has "
              + links.size()
              + " fulfilment link(s). Decide what happens to them: repeat the request with"
              + " reassignTo=<id of another store> to move them, or with unlink=true to remove"
              + " them. Nothing was deleted.",
          links,
          candidates,
          path,
          "Stores");
    }
  }

  /**
   * Called by {@code DELETE /product/{id}} inside its transaction, before the product row is
   * deleted. With links and no decision it refuses and asks; otherwise it moves the links to
   * another product (same stores, same warehouses) or removes them.
   */
  @Transactional(Transactional.TxType.MANDATORY)
  public void prepareProductDeletion(
      Long productId, Long reassignTo, boolean unlink, String path) {
    validateDecision(productId, reassignTo, unlink);
    // Lock order: products (ascending), then stores
    if (reassignTo != null) {
      new TreeSet<>(List.of(productId, reassignTo)).forEach(warehouseLocks::lockProduct);
      if (productRepository.findById(reassignTo) == null) {
        throw new FulfilmentException(
            "reassignTo product " + reassignTo + " does not exist. Nothing was deleted.", 400);
      }
    } else {
      warehouseLocks.lockProduct(productId);
    }

    List<Fulfilment> links = fulfilmentRepository.findWithDetails("f.product.id = ?1", productId);
    if (links.isEmpty()) {
      return;
    }
    if (reassignTo != null) {
      Product target = productRepository.findById(reassignTo);
      new TreeSet<>(links.stream().map(l -> l.store.id).toList())
          .forEach(warehouseLocks::lockStore);
      for (Fulfilment link : links) {
        if (fulfilmentRepository.exists(link.store.id, reassignTo, link.warehouseBusinessUnitCode)) {
          fulfilmentRepository.delete(link);
        } else {
          link.product = target;
        }
      }
      fulfilmentRepository.flush();
      try {
        for (Fulfilment link : links) {
          verifyStoreProduct(link.store, target);
          verifyStore(link.store);
          verifyWarehouse(link.warehouseBusinessUnitCode);
        }
      } catch (FulfilmentException e) {
        throw new FulfilmentException(
            "Cannot move the links to product " + target.name + ": " + e.getMessage()
                + " Nothing was deleted.",
            409);
      }
      LOGGER.infof(
          "Product %d deletion: %d fulfilment link(s) moved to product %d", productId, links.size(), reassignTo);
    } else if (unlink) {
      long removed = fulfilmentRepository.delete("product.id", productId);
      LOGGER.infof("Product %d deletion: %d fulfilment link(s) removed", productId, removed);
    } else {
      List<Map<String, Object>> candidates =
          productRepository.listAll(Sort.by("name")).stream()
              .filter(p -> !p.id.equals(productId))
              .map(p -> Map.<String, Object>of("id", p.id, "name", p.name))
              .toList();
      throw new DecisionRequiredException(
          "Product "
              + links.get(0).product.name
              + " still has "
              + links.size()
              + " fulfilment link(s). Decide what happens to them: repeat the request with"
              + " reassignTo=<id of another product> to move them, or with unlink=true to remove"
              + " them. Nothing was deleted.",
          links.stream().map(FulfilmentResponse::of).toList(),
          candidates,
          path,
          "Products");
    }
  }

  private static void validateDecision(Long id, Long reassignTo, boolean unlink) {
    if (reassignTo != null && unlink) {
      throw new FulfilmentException("Use either reassignTo or unlink=true, not both.", 400);
    }
    if (id.equals(reassignTo)) {
      throw new FulfilmentException("Cannot reassign the links to the same id.", 400);
    }
  }

  private void lockStoresInOrder(Long a, Long b) {
    warehouseLocks.lockStore(Math.min(a, b));
    warehouseLocks.lockStore(Math.max(a, b));
  }

  private static Store requireStore(Long id, int statusIfMissing) {
    Store store = Store.findById(id);
    if (store == null) {
      throw new FulfilmentException("Store with id of " + id + " does not exist.", statusIfMissing);
    }
    return store;
  }

  // ---------------------------------------------------------------- WarehouseFulfilments port

  @Override
  public List<FulfilmentLink> findLinks(String businessUnitCode) {
    return list(null, null, businessUnitCode).stream().map(FulfilmentResponse::toLink).toList();
  }

  @Override
  @Transactional(Transactional.TxType.MANDATORY)
  public void reassign(String fromCode, String toCode) {
    // The caller (archive use case) holds the locks on both codes already.
    List<Fulfilment> links = fulfilmentRepository.findWithDetails("f.warehouseBusinessUnitCode = ?1", fromCode);
    Set<Long> storeIds = new TreeSet<>();
    links.forEach(l -> storeIds.add(l.store.id));
    storeIds.forEach(warehouseLocks::lockStore); // ascending ids: deadlock-free

    for (Fulfilment link : links) {
      if (fulfilmentRepository.exists(link.store.id, link.product.id, toCode)) {
        fulfilmentRepository.delete(link); // target already serves it: merge
      } else {
        link.warehouseBusinessUnitCode = toCode;
      }
    }
    fulfilmentRepository.flush();

    try {
      verifyWarehouse(toCode);
      for (Fulfilment link : links) {
        verifyStoreProduct(link.store, link.product);
        verifyStore(link.store);
      }
    } catch (FulfilmentException e) {
      throw WarehouseException.conflict(
          "Cannot move the links of " + fromCode + " to " + toCode + ": " + e.getMessage()
              + " Nothing was archived.");
    }
    LOGGER.infof("Warehouse %s: %d fulfilment link(s) moved to %s", fromCode, links.size(), toCode);
  }

  @Override
  @Transactional(Transactional.TxType.MANDATORY)
  public void unlinkAll(String businessUnitCode) {
    long removed = fulfilmentRepository.delete("warehouseBusinessUnitCode", businessUnitCode);
    LOGGER.infof("Warehouse %s: %d fulfilment link(s) removed", businessUnitCode, removed);
  }

  // ---------------------------------------------------------------- rules

  private void verifyStoreProduct(Store store, Product product) {
    long warehouses = fulfilmentRepository.countWarehousesForStoreProduct(store.id, product.id);
    if (warehouses > MAX_WAREHOUSES_PER_PRODUCT_PER_STORE) {
      throw new FulfilmentException(
          "Product "
              + product.name
              + " would be fulfilled by "
              + warehouses
              + " warehouses for store "
              + store.name
              + " (max "
              + MAX_WAREHOUSES_PER_PRODUCT_PER_STORE
              + ").",
          409);
    }
  }

  private void verifyStore(Store store) {
    long warehouses = fulfilmentRepository.countWarehousesForStore(store.id);
    if (warehouses > MAX_WAREHOUSES_PER_STORE) {
      throw new FulfilmentException(
          "Store "
              + store.name
              + " would be fulfilled by "
              + warehouses
              + " different warehouses (max "
              + MAX_WAREHOUSES_PER_STORE
              + ").",
          409);
    }
  }

  private void verifyWarehouse(String warehouseCode) {
    long products = fulfilmentRepository.countProductsForWarehouse(warehouseCode);
    if (products > MAX_PRODUCTS_PER_WAREHOUSE) {
      throw new FulfilmentException(
          "Warehouse "
              + warehouseCode
              + " would store "
              + products
              + " product types (max "
              + MAX_PRODUCTS_PER_WAREHOUSE
              + ").",
          409);
    }
  }

  private static FulfilmentException notFound(Long id) {
    return new FulfilmentException("Fulfilment with id of " + id + " does not exist.", 404);
  }
}
