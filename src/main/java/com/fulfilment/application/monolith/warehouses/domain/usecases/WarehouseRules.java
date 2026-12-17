package com.fulfilment.application.monolith.warehouses.domain.usecases;

import com.fulfilment.application.monolith.common.InputRules;
import com.fulfilment.application.monolith.warehouses.domain.WarehouseException;
import com.fulfilment.application.monolith.warehouses.domain.models.Location;
import com.fulfilment.application.monolith.warehouses.domain.models.Warehouse;
import com.fulfilment.application.monolith.warehouses.domain.ports.LocationResolver;
import com.fulfilment.application.monolith.warehouses.domain.ports.WarehouseStore;
import java.util.List;
import java.util.Objects;

/** Validations shared by the create and replace use cases. */
final class WarehouseRules {

  private WarehouseRules() {}

  /** Required fields and non-negative numbers. */
  static void validateFields(Warehouse warehouse) {
    if (warehouse == null) {
      throw WarehouseException.invalid("Warehouse data is required.");
    }
    if (isBlank(warehouse.businessUnitCode)) {
      throw WarehouseException.invalid("businessUnitCode is required.");
    }
    if (!InputRules.BUSINESS_UNIT_CODE.matcher(warehouse.businessUnitCode).matches()) {
      throw WarehouseException.invalid(
          "businessUnitCode must be 1-64 letters, digits, '.', '_' or '-'.");
    }
    if (isBlank(warehouse.location)) {
      throw WarehouseException.invalid("location is required.");
    }
    if (warehouse.capacity == null || warehouse.capacity <= 0) {
      throw WarehouseException.invalid("capacity is required and must be greater than 0.");
    }
    if (warehouse.stock == null || warehouse.stock < 0) {
      throw WarehouseException.invalid("stock is required and cannot be negative.");
    }
  }

  /** Capacity and Stock Validation: the warehouse must be able to hold the stock informed. */
  static void ensureCapacityHoldsStock(Warehouse warehouse) {
    if (warehouse.stock > warehouse.capacity) {
      throw WarehouseException.invalid(
          "stock (" + warehouse.stock + ") exceeds capacity (" + warehouse.capacity + ").");
    }
  }

  /** Location Validation: the location must exist. */
  static Location resolveLocation(LocationResolver resolver, String identifier) {
    Location location = resolver.resolveByIdentifier(identifier);
    if (location == null) {
      throw WarehouseException.invalid("Location '" + identifier + "' is not a valid location.");
    }
    return location;
  }

  /**
   * Creation Feasibility + Capacity Validation: the location must have room for one more
   * warehouse, and the sum of all active capacities there must stay within the location maximum.
   *
   * @param ignoredWarehouseId an active warehouse to leave out of the count (the one being
   *     replaced), or {@code null}
   */
  static void ensureLocationCanTake(
      WarehouseStore store, Location location, Warehouse candidate, Long ignoredWarehouseId) {
    List<Warehouse> others =
        store.findActiveByLocation(location.identification).stream()
            .filter(w -> !Objects.equals(w.id, ignoredWarehouseId))
            .toList();

    if (others.size() >= location.maxNumberOfWarehouses) {
      throw WarehouseException.invalid(
          "Location '"
              + location.identification
              + "' already has the maximum number of warehouses ("
              + location.maxNumberOfWarehouses
              + ").");
    }

    // long arithmetic: with int, a huge capacity overflowed to a negative sum and passed the check
    long usedCapacity = others.stream().mapToLong(w -> w.capacity == null ? 0 : w.capacity).sum();
    if (usedCapacity + candidate.capacity > location.maxCapacity) {
      throw WarehouseException.invalid(
          "Capacity "
              + candidate.capacity
              + " exceeds what is left at location '"
              + location.identification
              + "' ("
              + Math.max(0, location.maxCapacity - usedCapacity)
              + " of "
              + location.maxCapacity
              + ").");
    }
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }
}
