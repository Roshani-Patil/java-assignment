package com.fulfilment.application.monolith.warehouses.domain.ports;

import com.fulfilment.application.monolith.warehouses.domain.models.Warehouse;
import java.time.LocalDateTime;
import java.util.List;

public interface WarehouseStore {

  List<Warehouse> getAll();

  void create(Warehouse warehouse);

  void update(Warehouse warehouse);

  void remove(Warehouse warehouse);

  /** @return the active (not archived) warehouse with this code, or {@code null}. */
  Warehouse findByBusinessUnitCode(String buCode);

  /** @return whether any warehouse, active or archived, has ever used this code. */
  boolean existsByBusinessUnitCode(String buCode);

  /** @return the warehouse with this id (active or archived), or {@code null}. */
  Warehouse findWarehouseById(Long id);

  /** @return all active (not archived) warehouses at the given location. */
  List<Warehouse> findActiveByLocation(String location);

  /**
   * Archives the warehouse only if it is still active, as one atomic conditional update.
   *
   * @return {@code false} if it was already archived (e.g. by a concurrent request)
   */
  boolean archiveIfActive(Long id, LocalDateTime archivedAt);
}
