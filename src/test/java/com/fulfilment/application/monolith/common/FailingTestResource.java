package com.fulfilment.application.monolith.common;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

/** Test-only endpoint (src/test, never packaged) that fails with an internal error. */
@Path("/test-only/failure")
public class FailingTestResource {

  @GET
  public String fail() {
    throw new IllegalStateException("secret internal detail: jdbc:postgresql://db-host/prod");
  }
}
