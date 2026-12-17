package com.fulfilment.application.monolith.products;

import io.quarkus.hibernate.orm.panache.PanacheRepository;
import jakarta.enterprise.context.ApplicationScoped;

/** Database access for {@link Product}; all queries come from Panache. */
@ApplicationScoped
public class ProductRepository implements PanacheRepository<Product> {}
