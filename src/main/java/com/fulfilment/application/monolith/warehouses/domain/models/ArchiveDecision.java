package com.fulfilment.application.monolith.warehouses.domain.models;

/**
 * What to do with the fulfilment links of a warehouse that is being archived (not replaced).
 *
 * <ul>
 *   <li>{@link Action#NONE}: no decision given; archiving is refused if links exist, and the caller
 *       is asked to choose.
 *   <li>{@link Action#REASSIGN}: move the links to another active warehouse.
 *   <li>{@link Action#UNLINK}: remove the links.
 * </ul>
 */
public record ArchiveDecision(Action action, String reassignTo) {

  public enum Action {
    NONE,
    REASSIGN,
    UNLINK
  }

  public static ArchiveDecision none() {
    return new ArchiveDecision(Action.NONE, null);
  }

  public static ArchiveDecision reassignTo(String businessUnitCode) {
    return new ArchiveDecision(Action.REASSIGN, businessUnitCode);
  }

  public static ArchiveDecision unlink() {
    return new ArchiveDecision(Action.UNLINK, null);
  }
}
