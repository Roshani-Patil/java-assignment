package com.fulfilment.application.monolith.warehouses.domain.ports;

import com.fulfilment.application.monolith.warehouses.domain.models.ArchiveDecision;
import com.fulfilment.application.monolith.warehouses.domain.models.Warehouse;

public interface ArchiveWarehouseOperation {

  /** Archives without a decision: refused if the warehouse still has fulfilment links. */
  default void archive(Warehouse warehouse) {
    archive(warehouse, ArchiveDecision.none());
  }

  void archive(Warehouse warehouse, ArchiveDecision decision);
}
