package com.fulfilment.application.monolith.warehouses.domain.models;

/** Read-only view of one "warehouse fulfils this product for this store" link. */
public record FulfilmentLink(
    Long id,
    Long storeId,
    String storeName,
    Long productId,
    String productName,
    String warehouseBusinessUnitCode) {}
