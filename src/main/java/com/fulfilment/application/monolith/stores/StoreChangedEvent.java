package com.fulfilment.application.monolith.stores;

/**
 * Fired by {@link StoreResource} when a store is created or updated. It carries a detached
 * snapshot of the store so observers never touch the managed entity after the transaction ends.
 */
public record StoreChangedEvent(Type type, Store store) {

  public enum Type {
    CREATED,
    UPDATED
  }

  public static StoreChangedEvent created(Store store) {
    return new StoreChangedEvent(Type.CREATED, snapshot(store));
  }

  public static StoreChangedEvent updated(Store store) {
    return new StoreChangedEvent(Type.UPDATED, snapshot(store));
  }

  private static Store snapshot(Store source) {
    Store copy = new Store(source.name);
    copy.id = source.id;
    copy.quantityProductsInStock = source.quantityProductsInStock;
    return copy;
  }
}
