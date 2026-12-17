package com.fulfilment.application.monolith.warehouses.domain;

import com.fulfilment.application.monolith.warehouses.domain.models.FulfilmentLink;
import java.util.List;

/**
 * Business-rule violation raised by the warehouse use cases. It is framework-free; the REST
 * adapter maps {@link Reason} to an HTTP status.
 */
public class WarehouseException extends RuntimeException {

  public enum Reason {
    /** The request breaks a validation rule (bad input, capacity, location limits...). */
    INVALID,
    /** The referenced warehouse does not exist. */
    NOT_FOUND,
    /** The request conflicts with current state (duplicate code, already archived). */
    CONFLICT,
    /**
     * The warehouse still fulfils products for stores: the caller must decide whether the links are
     * moved to another warehouse or removed. See {@link #affectedLinks()}.
     */
    DECISION_REQUIRED
  }

  private final Reason reason;
  private final List<FulfilmentLink> affectedLinks;
  private final List<String> candidateWarehouses;

  public WarehouseException(Reason reason, String message) {
    this(reason, message, List.of(), List.of());
  }

  private WarehouseException(
      Reason reason,
      String message,
      List<FulfilmentLink> affectedLinks,
      List<String> candidateWarehouses) {
    super(message);
    this.reason = reason;
    this.affectedLinks = affectedLinks;
    this.candidateWarehouses = candidateWarehouses;
  }

  public Reason reason() {
    return reason;
  }

  /** For DECISION_REQUIRED: the links that would be left without a warehouse. */
  public List<FulfilmentLink> affectedLinks() {
    return affectedLinks;
  }

  /** For DECISION_REQUIRED: business unit codes of active warehouses the links could move to. */
  public List<String> candidateWarehouses() {
    return candidateWarehouses;
  }

  public static WarehouseException decisionRequired(
      String message, List<FulfilmentLink> affectedLinks, List<String> candidateWarehouses) {
    return new WarehouseException(
        Reason.DECISION_REQUIRED,
        message,
        List.copyOf(affectedLinks),
        List.copyOf(candidateWarehouses));
  }

  public static WarehouseException invalid(String message) {
    return new WarehouseException(Reason.INVALID, message);
  }

  public static WarehouseException notFound(String message) {
    return new WarehouseException(Reason.NOT_FOUND, message);
  }

  public static WarehouseException conflict(String message) {
    return new WarehouseException(Reason.CONFLICT, message);
  }
}
