package com.fulfilment.application.monolith.fulfilment;

import com.fulfilment.application.monolith.fulfilment.FulfilmentDtos.CreateRequest;
import com.fulfilment.application.monolith.fulfilment.FulfilmentDtos.FulfilmentResponse;
import com.fulfilment.application.monolith.fulfilment.FulfilmentDtos.MoveStoreRequest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import java.util.List;

/**
 * Which warehouse fulfils which product for which store.
 *
 * <p>Rules: a product is fulfilled by at most 2 warehouses per store, a store by at most 3
 * warehouses, and a warehouse fulfils at most 5 product types.
 */
@Path("fulfilment")
@ApplicationScoped
@Produces("application/json")
@Consumes("application/json")
public class FulfilmentResource {

  @Inject FulfilmentService fulfilmentService;

  /** Lists links; every filter is optional. */
  @GET
  public List<FulfilmentResponse> list(
      @QueryParam("storeId") Long storeId,
      @QueryParam("productId") Long productId,
      @QueryParam("warehouseBusinessUnitCode") String warehouseBusinessUnitCode) {
    return fulfilmentService.list(storeId, productId, warehouseBusinessUnitCode);
  }

  @GET
  @Path("{id}")
  public FulfilmentResponse get(Long id) {
    return fulfilmentService.get(id);
  }

  @POST
  public Response create(CreateRequest request) {
    if (request == null) {
      throw new WebApplicationException("Request body is required.", 400);
    }
    FulfilmentResponse created =
        fulfilmentService.create(
            request.storeId,
            request.productId,
            request.warehouseBusinessUnitCode == null
                ? null
                : request.warehouseBusinessUnitCode.trim());
    return Response.status(201).entity(created).build();
  }

  /**
   * Moves all links of one store to another store (same products and warehouses). Links the target
   * already has are merged; the three rules are checked on the result.
   */
  @POST
  @Path("move-store")
  public FulfilmentService.MoveResult moveStore(MoveStoreRequest request) {
    if (request == null) {
      throw new WebApplicationException("Request body is required.", 400);
    }
    return fulfilmentService.moveStoreLinks(request.fromStoreId, request.toStoreId);
  }

  @DELETE
  @Path("{id}")
  public Response delete(Long id) {
    fulfilmentService.delete(id);
    return Response.noContent().build();
  }
}
