package com.fulfilment.application.monolith.warehouses.domain.usecases;

import com.fulfilment.application.monolith.warehouses.domain.WarehouseException;
import com.fulfilment.application.monolith.warehouses.domain.models.Location;
import com.fulfilment.application.monolith.warehouses.domain.models.Warehouse;
import com.fulfilment.application.monolith.warehouses.domain.ports.LocationResolver;
import com.fulfilment.application.monolith.warehouses.domain.ports.ReplaceWarehouseOperation;
import com.fulfilment.application.monolith.warehouses.domain.ports.WarehouseLocks;
import com.fulfilment.application.monolith.warehouses.domain.ports.WarehouseStore;
import jakarta.enterprise.context.ApplicationScoped;
import java.time.LocalDateTime;
import org.jboss.logging.Logger;

/**
 * Archives the active warehouse with the given business unit code and creates the new one in its
 * place, re-using the same code. Must run inside a transaction so both steps succeed or neither.
 */
@ApplicationScoped
public class ReplaceWarehouseUseCase implements ReplaceWarehouseOperation {

  private final WarehouseStore warehouseStore;
  private final LocationResolver locationResolver;
  private final WarehouseLocks warehouseLocks;

  private static final Logger LOGGER = Logger.getLogger(ReplaceWarehouseUseCase.class);

  public ReplaceWarehouseUseCase(
      WarehouseStore warehouseStore,
      LocationResolver locationResolver,
      WarehouseLocks warehouseLocks) {
    this.warehouseStore = warehouseStore;
    this.locationResolver = locationResolver;
    this.warehouseLocks = warehouseLocks;
  }

  @Override
  public void replace(Warehouse newWarehouse) {
    // Checks that need no stored data first, so bad requests never wait on a lock
    WarehouseRules.validateFields(newWarehouse);
    Location location = WarehouseRules.resolveLocation(locationResolver, newWarehouse.location);

    // Serialize with concurrent changes to this code and the target location, then read fresh
    // data. (The old location only gains room, so it needs no lock.)
    warehouseLocks.lockBusinessUnitCode(newWarehouse.businessUnitCode);
    warehouseLocks.lockLocation(location.identification);

    Warehouse current = warehouseStore.findByBusinessUnitCode(newWarehouse.businessUnitCode);
    if (current == null) {
      throw WarehouseException.notFound(
          "No active warehouse with business unit code '"
              + newWarehouse.businessUnitCode
              + "' to replace.");
    }

    // Capacity Accommodation: the new warehouse must fit the stock of the one it replaces
    if (newWarehouse.capacity < current.stock) {
      throw WarehouseException.invalid(
          "New capacity ("
              + newWarehouse.capacity
              + ") cannot accommodate the stock of the replaced warehouse ("
              + current.stock
              + ").");
    }

    // Stock Matching: the stock is carried over unchanged
    if (!newWarehouse.stock.equals(current.stock)) {
      throw WarehouseException.invalid(
          "New stock ("
              + newWarehouse.stock
              + ") must match the stock of the replaced warehouse ("
              + current.stock
              + ").");
    }

    WarehouseRules.ensureCapacityHoldsStock(newWarehouse);

    // Feasibility and Capacity at the location, not counting the warehouse being replaced
    WarehouseRules.ensureLocationCanTake(warehouseStore, location, newWarehouse, current.id);

    LocalDateTime now = LocalDateTime.now();

    // Atomic: fails if the old warehouse was archived by a concurrent DELETE meanwhile
    if (!warehouseStore.archiveIfActive(current.id, now)) {
      throw WarehouseException.conflict(
          "Warehouse "
              + current.businessUnitCode
              + " (id="
              + current.id
              + ") was archived by another request; nothing was replaced.");
    }

    newWarehouse.id = null;
    newWarehouse.createdAt = now;
    newWarehouse.archivedAt = null;
    warehouseStore.create(newWarehouse);
    LOGGER.infof(
        "Warehouse replaced: code=%s old id=%d (archived, %s) -> new id=%d (%s, capacity %d, stock %d)",
        newWarehouse.businessUnitCode, current.id, current.location, newWarehouse.id,
        newWarehouse.location, newWarehouse.capacity, newWarehouse.stock);
  }
}
