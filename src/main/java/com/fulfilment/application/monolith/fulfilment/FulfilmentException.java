package com.fulfilment.application.monolith.fulfilment;

import jakarta.ws.rs.WebApplicationException;

/** A fulfilment request that cannot be honoured; carries the HTTP status to answer with. */
public class FulfilmentException extends WebApplicationException {

  public FulfilmentException(String message, int status) {
    super(message, status);
  }
}
