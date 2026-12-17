package com.fulfilment.application.monolith.warehouses.domain.usecases;

import com.fulfilment.application.monolith.warehouses.domain.WarehouseException;
import com.fulfilment.application.monolith.warehouses.domain.models.ArchiveDecision;
import com.fulfilment.application.monolith.warehouses.domain.models.FulfilmentLink;
import com.fulfilment.application.monolith.warehouses.domain.models.Warehouse;
import com.fulfilment.application.monolith.warehouses.domain.ports.ArchiveWarehouseOperation;
import com.fulfilment.application.monolith.warehouses.domain.ports.WarehouseFulfilments;
import com.fulfilment.application.monolith.warehouses.domain.ports.WarehouseLocks;
import com.fulfilment.application.monolith.warehouses.domain.ports.WarehouseStore;
import jakarta.enterprise.context.ApplicationScoped;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Stream;
import org.jboss.logging.Logger;

/**
 * Archives (soft-deletes) a warehouse: it stays in the database as history.
 *
 * <p>Fulfilment links point at the business unit code. A replacement keeps the code, so links
 * follow it automatically. A plain archive leaves the code without an active warehouse, so if
 * links exist the caller must decide: move them to another warehouse, or remove them. Without a
 * decision the archive is refused with {@link WarehouseException.Reason#DECISION_REQUIRED}.
 *
 * <p>Must run inside a transaction: on any failure nothing is archived and no link is changed.
 */
@ApplicationScoped
public class ArchiveWarehouseUseCase implements ArchiveWarehouseOperation {

  private final WarehouseStore warehouseStore;
  private final WarehouseFulfilments warehouseFulfilments;
  private final WarehouseLocks warehouseLocks;

  private static final Logger LOGGER = Logger.getLogger(ArchiveWarehouseUseCase.class);

  public ArchiveWarehouseUseCase(
      WarehouseStore warehouseStore,
      WarehouseFulfilments warehouseFulfilments,
      WarehouseLocks warehouseLocks) {
    this.warehouseStore = warehouseStore;
    this.warehouseFulfilments = warehouseFulfilments;
    this.warehouseLocks = warehouseLocks;
  }

  @Override
  public void archive(Warehouse warehouse, ArchiveDecision decision) {
    if (warehouse == null) {
      throw WarehouseException.notFound("Warehouse not found.");
    }
    if (decision == null) {
      decision = ArchiveDecision.none();
    }
    String code = warehouse.businessUnitCode;
    String target = decision.reassignTo();

    if (decision.action() == ArchiveDecision.Action.REASSIGN) {
      if (target == null || target.isBlank()) {
        throw WarehouseException.invalid("reassignTo must be a business unit code.");
      }
      if (target.equals(code)) {
        throw WarehouseException.invalid("Cannot reassign links of " + code + " to itself.");
      }
    }
    if (warehouse.isArchived()) {
      throw alreadyArchived(warehouse);
    }

    // Lock the code(s) in sorted order (see WarehouseLocks) before reading any link
    Stream.of(code, decision.action() == ArchiveDecision.Action.REASSIGN ? target : null)
        .filter(c -> c != null)
        .sorted()
        .forEach(warehouseLocks::lockBusinessUnitCode);

    // Under the code lock no link, replacement or other archive of this code can run. Make sure
    // the warehouse is still the active one for its code (it may have been archived or replaced
    // just before we got the lock), then decide about the links BEFORE changing anything, so
    // asking the caller never has side effects.
    Warehouse active = warehouseStore.findByBusinessUnitCode(code);
    if (active == null || !active.id.equals(warehouse.id)) {
      throw alreadyArchived(warehouse);
    }

    List<FulfilmentLink> links = warehouseFulfilments.findLinks(code);
    if (!links.isEmpty() && decision.action() == ArchiveDecision.Action.NONE) {
      LOGGER.infof(
          "Archive of warehouse %s (id=%d) needs a decision: %d fulfilment link(s)",
          code, warehouse.id, links.size());
      throw WarehouseException.decisionRequired(
          "Warehouse "
              + code
              + " still fulfils "
              + links.size()
              + " product/store link(s). Decide what happens to them: repeat the request with"
              + " reassignTo=<business unit code of another active warehouse> to move them, or"
              + " with unlink=true to remove them. Nothing was archived.",
          links,
          candidateWarehouses(code));
    }
    if (!links.isEmpty()
        && decision.action() == ArchiveDecision.Action.REASSIGN
        && warehouseStore.findByBusinessUnitCode(target) == null) {
      throw WarehouseException.invalid(
          "reassignTo '" + target + "' is not an active warehouse. Nothing was archived.");
    }

    // Atomic: only one of several simultaneous requests can archive it
    LocalDateTime now = LocalDateTime.now();
    if (!warehouseStore.archiveIfActive(warehouse.id, now)) {
      throw alreadyArchived(warehouse);
    }

    if (!links.isEmpty()) {
      if (decision.action() == ArchiveDecision.Action.UNLINK) {
        warehouseFulfilments.unlinkAll(code);
      } else {
        // may throw if a fulfilment rule would break; the transaction then rolls back the archive
        warehouseFulfilments.reassign(code, target);
      }
    }

    warehouse.archivedAt = now;
    LOGGER.infof(
        "Warehouse archived: id=%d code=%s, %d fulfilment link(s) %s",
        warehouse.id, code, links.size(),
        links.isEmpty() ? "-" : decision.action() == ArchiveDecision.Action.UNLINK ? "removed" : "moved to " + target);
  }

  private List<String> candidateWarehouses(String excludedCode) {
    return warehouseStore.getAll().stream()
        .filter(w -> !w.isArchived() && !w.businessUnitCode.equals(excludedCode))
        .map(w -> w.businessUnitCode)
        .sorted()
        .toList();
  }

  private static WarehouseException alreadyArchived(Warehouse warehouse) {
    return WarehouseException.conflict(
        "Warehouse "
            + warehouse.businessUnitCode
            + " (id="
            + warehouse.id
            + ") is already archived.");
  }
}
