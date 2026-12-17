package com.fulfilment.application.monolith.fulfilment;

/** The constraints of the fulfilment feature (CODE_ASSIGNMENT.md, bonus task). */
public final class FulfilmentRules {

  /** 1. Each Product can be fulfilled by a maximum of 2 different Warehouses per Store. */
  public static final int MAX_WAREHOUSES_PER_PRODUCT_PER_STORE = 2;

  /** 2. Each Store can be fulfilled by a maximum of 3 different Warehouses. */
  public static final int MAX_WAREHOUSES_PER_STORE = 3;

  /** 3. Each Warehouse can store maximally 5 types of Products. */
  public static final int MAX_PRODUCTS_PER_WAREHOUSE = 5;

  private FulfilmentRules() {}
}
