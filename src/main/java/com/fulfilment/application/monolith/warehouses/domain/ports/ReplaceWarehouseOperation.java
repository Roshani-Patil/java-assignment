package com.fulfilment.application.monolith.warehouses.domain.ports;

import com.fulfilment.application.monolith.warehouses.domain.models.Warehouse;

/**
 * Replaces the active warehouse that has the given warehouse's business unit code: the old one is
 * archived and the given one is created with the same code. Besides the creation rules, the new
 * capacity must hold the old stock and the stock must be the same.
 */
public interface ReplaceWarehouseOperation {
  /** @param warehouse the new warehouse; its business unit code selects the one to replace */
  void replace(Warehouse warehouse);
}
