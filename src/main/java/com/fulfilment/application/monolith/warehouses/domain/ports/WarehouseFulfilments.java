package com.fulfilment.application.monolith.warehouses.domain.ports;

import com.fulfilment.application.monolith.warehouses.domain.models.FulfilmentLink;
import java.util.List;

/**
 * The fulfilment links (store + product served by a warehouse) seen from the warehouse domain.
 *
 * <p>Links reference a warehouse by business unit code, so a replacement keeps them automatically.
 * Only a plain archive needs this port, to find, move or remove them. Implementations run in the
 * caller's transaction and expect the business unit code locks to be held already.
 */
public interface WarehouseFulfilments {

  List<FulfilmentLink> findLinks(String businessUnitCode);

  /**
   * Moves every link of {@code fromCode} to {@code toCode}, merging links that already exist there.
   *
   * @throws com.fulfilment.application.monolith.warehouses.domain.WarehouseException (CONFLICT) if
   *     the result would break a fulfilment rule
   */
  void reassign(String fromCode, String toCode);

  void unlinkAll(String businessUnitCode);
}
