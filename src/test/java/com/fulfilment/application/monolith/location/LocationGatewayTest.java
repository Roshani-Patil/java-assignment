package com.fulfilment.application.monolith.location;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fulfilment.application.monolith.warehouses.domain.models.Location;
import org.junit.jupiter.api.Test;

class LocationGatewayTest {

  private final LocationGateway locationGateway = new LocationGateway();

  @Test
  void resolvesExistingLocation() {
    Location location = locationGateway.resolveByIdentifier("ZWOLLE-001");

    assertNotNull(location);
    assertEquals("ZWOLLE-001", location.identification);
    assertEquals(1, location.maxNumberOfWarehouses);
    assertEquals(40, location.maxCapacity);
  }

  @Test
  void resolvesAnotherExistingLocation() {
    Location location = locationGateway.resolveByIdentifier("AMSTERDAM-001");

    assertNotNull(location);
    assertEquals(5, location.maxNumberOfWarehouses);
    assertEquals(100, location.maxCapacity);
  }

  @Test
  void returnsNullForUnknownLocation() {
    assertNull(locationGateway.resolveByIdentifier("ROTTERDAM-001"));
  }

  @Test
  void returnsNullForNullOrBlankIdentifier() {
    assertNull(locationGateway.resolveByIdentifier(null));
    assertNull(locationGateway.resolveByIdentifier(""));
    assertNull(locationGateway.resolveByIdentifier("   "));
  }

  @Test
  void matchingIsCaseSensitive() {
    assertNull(locationGateway.resolveByIdentifier("zwolle-001"));
  }
}
