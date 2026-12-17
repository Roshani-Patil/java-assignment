package com.fulfilment.application.monolith.warehouses.adapters.database;

import com.fulfilment.application.monolith.warehouses.domain.models.Warehouse;
import com.fulfilment.application.monolith.warehouses.domain.ports.WarehouseStore;
import io.quarkus.hibernate.orm.panache.PanacheRepository;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;
import java.time.LocalDateTime;
import java.util.List;

/**
 * PostgreSQL implementation of the {@link WarehouseStore} port, using Panache on {@link
 * DbWarehouse}. It converts between the database entity and the domain model, so the use cases
 * never touch JPA entities.
 */
@ApplicationScoped
public class WarehouseRepository implements WarehouseStore, PanacheRepository<DbWarehouse> {

  @Override
  public List<Warehouse> getAll() {
    return this.listAll(Sort.by("id")).stream().map(DbWarehouse::toWarehouse).toList();
  }

  @Override
  public void create(Warehouse warehouse) {
    DbWarehouse entity = DbWarehouse.fromWarehouse(warehouse);
    persist(entity);
    warehouse.id = entity.id;
  }

  @Override
  public void update(Warehouse warehouse) {
    DbWarehouse entity = warehouse.id == null ? null : findById(warehouse.id);
    if (entity == null) {
      throw new IllegalStateException(
          "Cannot update a warehouse that is not stored (id=" + warehouse.id + ")");
    }
    entity.copyFrom(warehouse); // managed entity: flushed on commit
  }

  @Override
  public void remove(Warehouse warehouse) {
    if (warehouse.id != null) {
      deleteById(warehouse.id);
    }
  }

  @Override
  public Warehouse findByBusinessUnitCode(String buCode) {
    return find("businessUnitCode = ?1 and archivedAt is null", buCode)
        .firstResultOptional()
        .map(DbWarehouse::toWarehouse)
        .orElse(null);
  }

  @Override
  public boolean existsByBusinessUnitCode(String buCode) {
    return count("businessUnitCode", buCode) > 0;
  }

  /** One conditional UPDATE, so of several simultaneous archives exactly one wins. */
  @Override
  public boolean archiveIfActive(Long id, LocalDateTime archivedAt) {
    // Single conditional UPDATE: PostgreSQL row-locks the warehouse, and a concurrent request that
    // waited on that lock re-checks "archivedAt is null" and updates 0 rows.
    return update("archivedAt = ?1 where id = ?2 and archivedAt is null", archivedAt, id) == 1;
  }

  @Override
  public Warehouse findWarehouseById(Long id) {
    DbWarehouse entity = id == null ? null : findById(id);
    return entity == null ? null : entity.toWarehouse();
  }

  @Override
  public List<Warehouse> findActiveByLocation(String location) {
    return list("location = ?1 and archivedAt is null", location).stream()
        .map(DbWarehouse::toWarehouse)
        .toList();
  }
}
