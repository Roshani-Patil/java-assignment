package com.fulfilment.application.monolith.warehouses.domain.models;

import java.time.LocalDateTime;

/**
 * A warehouse unit, as seen by the use cases (independent of the database).
 *
 * <p>The <b>business unit code</b> identifies the unit over time: when a warehouse is replaced, the
 * old one is archived and the new one takes the same code. So several rows can share a code, but at
 * most one of them is active ({@code archivedAt == null}).
 */
public class Warehouse {

  // technical identifier (database id); null until the warehouse is stored
  public Long id;

  // business identifier: unique among active warehouses, reused when a warehouse is replaced
  public String businessUnitCode;

  public String location;

  public Integer capacity;

  public Integer stock;

  public LocalDateTime createdAt;

  public LocalDateTime archivedAt;

  public boolean isArchived() {
    return archivedAt != null;
  }
}
