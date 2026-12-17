package com.fulfilment.application.monolith.warehouses.domain.ports;

import com.fulfilment.application.monolith.warehouses.domain.models.Warehouse;

/**
 * Creates a warehouse after checking: code format and that the code was never used, valid location,
 * room for another warehouse at the location, location capacity, and capacity &gt;= stock. Violations
 * throw {@link com.fulfilment.application.monolith.warehouses.domain.WarehouseException}.
 */
public interface CreateWarehouseOperation {
  /** Validates and stores the warehouse; on success its id and creation time are filled in. */
  void create(Warehouse warehouse);
}
