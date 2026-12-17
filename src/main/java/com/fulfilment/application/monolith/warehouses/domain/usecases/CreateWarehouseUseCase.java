package com.fulfilment.application.monolith.warehouses.domain.usecases;

import com.fulfilment.application.monolith.warehouses.domain.WarehouseException;
import com.fulfilment.application.monolith.warehouses.domain.models.Location;
import com.fulfilment.application.monolith.warehouses.domain.models.Warehouse;
import com.fulfilment.application.monolith.warehouses.domain.ports.CreateWarehouseOperation;
import com.fulfilment.application.monolith.warehouses.domain.ports.LocationResolver;
import com.fulfilment.application.monolith.warehouses.domain.ports.WarehouseLocks;
import com.fulfilment.application.monolith.warehouses.domain.ports.WarehouseStore;
import jakarta.enterprise.context.ApplicationScoped;
import java.time.LocalDateTime;
import org.jboss.logging.Logger;

/** Creates a warehouse. Must run inside a transaction (the locks live until it ends). */
@ApplicationScoped
public class CreateWarehouseUseCase implements CreateWarehouseOperation {

  private final WarehouseStore warehouseStore;
  private final LocationResolver locationResolver;
  private final WarehouseLocks warehouseLocks;

  private static final Logger LOGGER = Logger.getLogger(CreateWarehouseUseCase.class);

  public CreateWarehouseUseCase(
      WarehouseStore warehouseStore,
      LocationResolver locationResolver,
      WarehouseLocks warehouseLocks) {
    this.warehouseStore = warehouseStore;
    this.locationResolver = locationResolver;
    this.warehouseLocks = warehouseLocks;
  }

  @Override
  public void create(Warehouse warehouse) {
    // Checks that need no stored data first, so bad requests never wait on a lock
    WarehouseRules.validateFields(warehouse);
    WarehouseRules.ensureCapacityHoldsStock(warehouse);
    Location location = WarehouseRules.resolveLocation(locationResolver, warehouse.location);

    // Serialize with any concurrent change to the same code or location, then read fresh data
    warehouseLocks.lockBusinessUnitCode(warehouse.businessUnitCode);
    warehouseLocks.lockLocation(location.identification);

    // Business Unit Code Verification: a code is never reused, not even one that was archived
    // (re-using a code is reserved for the replace operation)
    if (warehouseStore.existsByBusinessUnitCode(warehouse.businessUnitCode)) {
      throw WarehouseException.conflict(
          "Business unit code '"
              + warehouse.businessUnitCode
              + "' is already in use or belonged to an archived warehouse; codes cannot be"
              + " reused. Use the replacement operation to take over an active code.");
    }

    // Creation Feasibility, Capacity Validation
    WarehouseRules.ensureLocationCanTake(warehouseStore, location, warehouse, null);

    warehouse.id = null;
    warehouse.createdAt = LocalDateTime.now();
    warehouse.archivedAt = null;

    // if all went well, create the warehouse
    warehouseStore.create(warehouse);
    LOGGER.infof(
        "Warehouse created: id=%d code=%s location=%s capacity=%d stock=%d",
        warehouse.id, warehouse.businessUnitCode, warehouse.location, warehouse.capacity, warehouse.stock);
  }
}
