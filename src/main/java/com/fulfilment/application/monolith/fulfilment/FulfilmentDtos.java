package com.fulfilment.application.monolith.fulfilment;

import com.fulfilment.application.monolith.warehouses.domain.models.FulfilmentLink;

/** Request and response bodies of the fulfilment API. */
public final class FulfilmentDtos {

  private FulfilmentDtos() {}

  /** Body of {@code POST /fulfilment}. */
  public static class CreateRequest {
    public Long storeId;
    public Long productId;
    public String warehouseBusinessUnitCode;
  }

  /** Body of {@code POST /fulfilment/move-store}. */
  public static class MoveStoreRequest {
    public Long fromStoreId;
    public Long toStoreId;
  }

  /** One link as returned by the API. */
  public record FulfilmentResponse(
      Long id,
      Long storeId,
      String storeName,
      Long productId,
      String productName,
      String warehouseBusinessUnitCode) {

    static FulfilmentResponse of(Fulfilment f) {
      return new FulfilmentResponse(
          f.id,
          f.store.id,
          f.store.name,
          f.product.id,
          f.product.name,
          f.warehouseBusinessUnitCode);
    }

    FulfilmentLink toLink() {
      return new FulfilmentLink(
          id, storeId, storeName, productId, productName, warehouseBusinessUnitCode);
    }
  }
}
