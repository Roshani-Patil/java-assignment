package com.fulfilment.application.monolith.products;

import jakarta.persistence.Cacheable;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import java.math.BigDecimal;

/**
 * A product sold to customers in the stores (table {@code product}).
 *
 * <p>The name is unique. Description and price are optional. Stores and warehouses are linked to
 * products through {@link com.fulfilment.application.monolith.fulfilment.Fulfilment} links.
 */
@Entity
@Cacheable
public class Product {

  @Id @GeneratedValue public Long id;

  @Column(length = 40, unique = true)
  /** Unique, at most 40 characters, no control characters. */
  public String name;

  @Column(nullable = true)
  /** Optional free text, at most 255 characters. */
  public String description;

  @Column(precision = 10, scale = 2, nullable = true)
  /** Optional, not negative, at most 2 decimals and 99,999,999.99. */
  public BigDecimal price;

  /** Units in stock; never negative. */
  public int stock;

  public Product() {}

  public Product(String name) {
    this.name = name;
  }
}
