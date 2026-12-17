package com.fulfilment.application.monolith.fulfilment;

import com.fulfilment.application.monolith.products.Product;
import com.fulfilment.application.monolith.stores.Store;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * "This warehouse fulfils this product for this store."
 *
 * <p>Store and product are real foreign keys (deleting a store or product deletes its links). The
 * warehouse is referenced by <b>business unit code</b>, not by row id: a replacement creates a new
 * row with the same code, so the link follows the active warehouse automatically. (The code is not
 * unique across history, so it cannot be a database foreign key; the application checks it.)
 */
@Entity
@Table(
    name = "fulfilment",
    uniqueConstraints =
        @UniqueConstraint(
            name = "fulfilment_store_product_warehouse_uq",
            columnNames = {"store_id", "product_id", "warehouseBusinessUnitCode"}),
    indexes = @Index(name = "fulfilment_warehouse_idx", columnList = "warehouseBusinessUnitCode"))
public class Fulfilment {

  @Id @GeneratedValue public Long id;

  @ManyToOne(optional = false, fetch = FetchType.LAZY)
  @JoinColumn(name = "store_id", nullable = false)
  @OnDelete(action = OnDeleteAction.CASCADE)
  public Store store;

  @ManyToOne(optional = false, fetch = FetchType.LAZY)
  @JoinColumn(name = "product_id", nullable = false)
  @OnDelete(action = OnDeleteAction.CASCADE)
  public Product product;

  @Column(nullable = false)
  public String warehouseBusinessUnitCode;

  public LocalDateTime createdAt;
}
