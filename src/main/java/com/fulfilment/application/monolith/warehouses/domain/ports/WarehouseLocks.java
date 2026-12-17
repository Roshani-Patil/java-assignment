package com.fulfilment.application.monolith.warehouses.domain.ports;

/**
 * Serializes concurrent warehouse changes that must see each other's results.
 *
 * <p>Locks are held until the current transaction ends (commit or rollback), so callers must run
 * inside a transaction and must take the locks <b>before</b> reading the data they validate.
 *
 * <p>To stay deadlock-free, locks are always taken in this global order, several keys of one kind
 * in ascending order:
 *
 * <ol>
 *   <li>business unit codes
 *   <li>product ids
 *   <li>store ids
 * </ol>
 *
 * A location lock is only ever taken after a business unit code and never together with product or
 * store locks. A transaction never asks for a lock that comes earlier in the order than one it
 * already holds.
 */
public interface WarehouseLocks {

  /** Blocks until no other transaction holds the lock for this business unit code. */
  void lockBusinessUnitCode(String businessUnitCode);

  /** Blocks until no other transaction holds the lock for this location. */
  void lockLocation(String location);

  /** Blocks until no other transaction holds the lock for this product's fulfilment links. */
  void lockProduct(Long productId);

  /** Blocks until no other transaction holds the lock for this store's fulfilment links. */
  void lockStore(Long storeId);
}
