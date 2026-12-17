package com.fulfilment.application.monolith.warehouses.domain.ports;

import com.fulfilment.application.monolith.warehouses.domain.models.Location;

/** Looks up a {@link com.fulfilment.application.monolith.warehouses.domain.models.Location}. */
public interface LocationResolver {
  /** @return the location with this identifier, or {@code null} if there is none. */
  Location resolveByIdentifier(String identifier);
}
