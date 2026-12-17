package com.fulfilment.application.monolith.stores;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Cacheable;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;

/**
 * A physical store where products are sold (table {@code store}).
 *
 * <p>Every created or updated store is mirrored to the legacy store register after commit, see
 * {@link LegacyStoreSyncObserver}.
 */
@Entity
@Cacheable
public class Store extends PanacheEntity {

  @Column(length = 40, unique = true)
  /** Unique, at most 40 characters, no control characters. */
  public String name;

  /** Number of product units in the store; never negative. */
  public int quantityProductsInStock;

  public Store() {}

  public Store(String name) {
    this.name = name;
  }
}
