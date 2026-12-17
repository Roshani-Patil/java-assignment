package com.fulfilment.application.monolith.warehouses.adapters.restapi;

import com.fulfilment.application.monolith.warehouses.domain.WarehouseException;
import com.fulfilment.application.monolith.warehouses.domain.models.ArchiveDecision;
import com.fulfilment.application.monolith.warehouses.domain.ports.ArchiveWarehouseOperation;
import com.fulfilment.application.monolith.warehouses.domain.ports.CreateWarehouseOperation;
import com.fulfilment.application.monolith.warehouses.domain.ports.ReplaceWarehouseOperation;
import com.fulfilment.application.monolith.warehouses.domain.ports.WarehouseStore;
import com.warehouse.api.WarehouseResource;
import com.warehouse.api.beans.Warehouse;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * REST API for warehouses ({@code /warehouse}). The interface {@link WarehouseResource} and the bean
 * {@link Warehouse} are generated from {@code openapi/warehouse-openapi.yaml}; this class only maps
 * between the API and the use cases, and turns {@link WarehouseException} reasons into HTTP
 * statuses: INVALID 400, NOT_FOUND 404, CONFLICT 409, DECISION_REQUIRED 409 with a body that lists
 * the affected fulfilment links and the choices. Successful creation answers 201 through {@link
 * WarehouseCreatedStatusFilter}.
 */
@RequestScoped
public class WarehouseResourceImpl implements WarehouseResource {

  @Inject WarehouseStore warehouseStore;
  @Inject CreateWarehouseOperation createWarehouseOperation;
  @Inject ReplaceWarehouseOperation replaceWarehouseOperation;
  @Inject ArchiveWarehouseOperation archiveWarehouseOperation;
  @Context UriInfo uriInfo;

  /** Lists the active warehouses; archived ones are kept in the database only as history. */
  @Override
  public List<Warehouse> listAllWarehousesUnits() {
    return warehouseStore.getAll().stream()
        .filter(w -> !w.isArchived())
        .map(this::toWarehouseResponse)
        .toList();
  }

  /** Creates a warehouse (201); every rule of {@code CreateWarehouseOperation} applies. */
  @Override
  @Transactional // answered with 201 by WarehouseCreatedStatusFilter
  public Warehouse createANewWarehouseUnit(@NotNull Warehouse data) {
    var warehouse = toDomain(requireBody(data));
    handle(() -> createWarehouseOperation.create(warehouse));
    return toWarehouseResponse(warehouse);
  }

  /** A warehouse by database id, active or archived; 404 for unknown or non-numeric ids. */
  @Override
  public Warehouse getAWarehouseUnitByID(String id) {
    return toWarehouseResponse(findOr404(id));
  }

  /**
   * Archives a warehouse (204). If it still fulfils products for stores, the caller must choose:
   * {@code reassignTo=<code>} moves the links to another active warehouse, {@code unlink=true}
   * removes them; without a choice the answer is 409 listing the links and candidate warehouses.
   */
  @Override
  @Transactional
  public void archiveAWarehouseUnitByID(String id, String reassignTo, Boolean unlink) {
    boolean wantsReassign = reassignTo != null && !reassignTo.isBlank();
    boolean wantsUnlink = Boolean.TRUE.equals(unlink);
    if (wantsReassign && wantsUnlink) {
      throw new WebApplicationException("Use either reassignTo or unlink=true, not both.", 400);
    }
    ArchiveDecision decision =
        wantsReassign
            ? ArchiveDecision.reassignTo(reassignTo.trim())
            : wantsUnlink ? ArchiveDecision.unlink() : ArchiveDecision.none();

    var warehouse = findOr404(id);
    handle(() -> archiveWarehouseOperation.archive(warehouse, decision));
  }

  /**
   * Replaces the active warehouse with this business unit code (200). A code in the body must match
   * the path. Fulfilment links follow automatically because they point to the code.
   */
  @Override
  @Transactional
  public Warehouse replaceTheCurrentActiveWarehouse(
      String businessUnitCode, @NotNull Warehouse data) {
    requireBody(data);
    if (data.getBusinessUnitCode() != null
        && !data.getBusinessUnitCode().equals(businessUnitCode)) {
      throw new WebApplicationException(
          "businessUnitCode in the body ("
              + data.getBusinessUnitCode()
              + ") must match the one in the path ("
              + businessUnitCode
              + ").",
          400);
    }
    var warehouse = toDomain(data);
    warehouse.businessUnitCode = businessUnitCode;
    handle(() -> replaceWarehouseOperation.replace(warehouse));
    return toWarehouseResponse(warehouse);
  }

  private com.fulfilment.application.monolith.warehouses.domain.models.Warehouse findOr404(
      String id) {
    Long numericId;
    try {
      numericId = Long.valueOf(id);
    } catch (NumberFormatException e) {
      throw new WebApplicationException("Warehouse with id of " + id + " does not exist.", 404);
    }
    var warehouse = warehouseStore.findWarehouseById(numericId);
    if (warehouse == null) {
      throw new WebApplicationException("Warehouse with id of " + id + " does not exist.", 404);
    }
    return warehouse;
  }

  /** Runs a use case and translates its business-rule errors into HTTP statuses. */
  private void handle(Runnable useCase) {
    try {
      useCase.run();
    } catch (WarehouseException e) {
      if (e.reason() == WarehouseException.Reason.DECISION_REQUIRED) {
        throw new WebApplicationException(decisionRequiredResponse(e));
      }
      int status =
          switch (e.reason()) {
            case INVALID -> 400;
            case NOT_FOUND -> 404;
            case CONFLICT, DECISION_REQUIRED -> 409;
          };
      throw new WebApplicationException(e.getMessage(), status);
    }
  }

  /**
   * 409 that "asks" the caller what to do with the links of the warehouse being archived: it lists
   * the affected store/product links, the active warehouses they could move to, and the two ways
   * to repeat the request.
   */
  private Response decisionRequiredResponse(WarehouseException e) {
    String path = uriInfo.getRequestUri().getRawPath();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", 409);
    body.put("decisionRequired", true);
    body.put("error", e.getMessage());
    body.put("affectedFulfilments", e.affectedLinks());
    body.put("candidateWarehouses", e.candidateWarehouses());
    body.put(
        "options",
        List.of(
            Map.of(
                "description", "Move the links to another active warehouse",
                "request", "DELETE " + path + "?reassignTo=<businessUnitCode>"),
            Map.of(
                "description", "Remove the links (the stores/products keep no warehouse)",
                "request", "DELETE " + path + "?unlink=true")));
    return Response.status(409).type(MediaType.APPLICATION_JSON).entity(body).build();
  }

  private static Warehouse requireBody(Warehouse data) {
    if (data == null) {
      throw new WebApplicationException("Request body is required.", 400);
    }
    return data;
  }

  private com.fulfilment.application.monolith.warehouses.domain.models.Warehouse toDomain(
      Warehouse data) {
    var warehouse = new com.fulfilment.application.monolith.warehouses.domain.models.Warehouse();
    warehouse.businessUnitCode = data.getBusinessUnitCode();
    warehouse.location = data.getLocation();
    warehouse.capacity = data.getCapacity();
    warehouse.stock = data.getStock();
    return warehouse;
  }

  private Warehouse toWarehouseResponse(
      com.fulfilment.application.monolith.warehouses.domain.models.Warehouse warehouse) {
    var response = new Warehouse();
    response.setId(warehouse.id == null ? null : warehouse.id.toString());
    response.setBusinessUnitCode(warehouse.businessUnitCode);
    response.setLocation(warehouse.location);
    response.setCapacity(warehouse.capacity);
    response.setStock(warehouse.stock);

    return response;
  }
}
