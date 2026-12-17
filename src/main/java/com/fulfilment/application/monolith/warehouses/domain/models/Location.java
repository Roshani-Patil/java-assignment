package com.fulfilment.application.monolith.warehouses.domain.models;

/**
 * A place where warehouses can be built, with its limits. The list of locations is fixed and
 * provided by {@link com.fulfilment.application.monolith.location.LocationGateway}.
 */
public class Location {
  /** Identifier such as {@code AMSTERDAM-001}. */
  public String identification;

  // maximum number of warehouses that can be created in this location
  public int maxNumberOfWarehouses;

  // maximum capacity of the location summing all the warehouse capacities
  public int maxCapacity;

  public Location(String identification, int maxNumberOfWarehouses, int maxCapacity) {
    this.identification = identification;
    this.maxNumberOfWarehouses = maxNumberOfWarehouses;
    this.maxCapacity = maxCapacity;
  }
}
