package com.fulfilment.application.monolith.warehouses.adapters.restapi;

import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.ext.Provider;

/**
 * The OpenAPI spec says a successful warehouse creation answers 201 Created, but the generated
 * {@code WarehouseResource} interface returns the bean directly (which defaults to 200) and cannot
 * be edited. This filter upgrades that one successful response to 201.
 */
@Provider
public class WarehouseCreatedStatusFilter implements ContainerResponseFilter {

  @Context ResourceInfo resourceInfo;

  @Override
  public void filter(ContainerRequestContext request, ContainerResponseContext response) {
    if (response.getStatus() == 200
        && resourceInfo.getResourceMethod() != null
        && resourceInfo.getResourceClass() != null
        && WarehouseResourceImpl.class.isAssignableFrom(resourceInfo.getResourceClass())
        && "createANewWarehouseUnit".equals(resourceInfo.getResourceMethod().getName())) {
      response.setStatus(201);
    }
  }
}
