package com.fulfilment.application.monolith.fulfilment;

import io.quarkus.hibernate.orm.panache.PanacheRepository;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;

@ApplicationScoped
public class FulfilmentRepository implements PanacheRepository<Fulfilment> {

  /** Links with store and product loaded, so they can be described after the query. */
  public List<Fulfilment> findWithDetails(String where, Object... params) {
    String jpql =
        "select f from Fulfilment f join fetch f.store join fetch f.product"
            + (where == null || where.isBlank() ? "" : " where " + where)
            + " order by f.id";
    return find(jpql, params).list();
  }

  public boolean exists(Long storeId, Long productId, String warehouseCode) {
    return count(
            "store.id = ?1 and product.id = ?2 and warehouseBusinessUnitCode = ?3",
            storeId,
            productId,
            warehouseCode)
        > 0;
  }

  /** Rule 1: distinct warehouses fulfilling this product for this store. */
  public long countWarehousesForStoreProduct(Long storeId, Long productId) {
    return countDistinct(
        "select count(distinct f.warehouseBusinessUnitCode) from Fulfilment f"
            + " where f.store.id = ?1 and f.product.id = ?2",
        storeId,
        productId);
  }

  /** Rule 2: distinct warehouses fulfilling anything for this store. */
  public long countWarehousesForStore(Long storeId) {
    return countDistinct(
        "select count(distinct f.warehouseBusinessUnitCode) from Fulfilment f"
            + " where f.store.id = ?1",
        storeId);
  }

  /** Rule 3: distinct products this warehouse fulfils (for any store). */
  public long countProductsForWarehouse(String warehouseCode) {
    return countDistinct(
        "select count(distinct f.product.id) from Fulfilment f"
            + " where f.warehouseBusinessUnitCode = ?1",
        warehouseCode);
  }

  private long countDistinct(String jpql, Object... params) {
    var query = getEntityManager().createQuery(jpql, Long.class);
    for (int i = 0; i < params.length; i++) {
      query.setParameter(i + 1, params[i]);
    }
    return query.getSingleResult();
  }
}
