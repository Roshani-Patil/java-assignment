package com.fulfilment.application.monolith.stores;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.event.TransactionPhase;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

/**
 * Propagates store changes to the legacy system only once they are committed to our database.
 *
 * <p>{@code TransactionPhase.AFTER_SUCCESS} makes CDI hold the event until the surrounding
 * transaction commits; if it rolls back, the observer is never called, so the legacy system
 * never receives unconfirmed data.
 */
@ApplicationScoped
public class LegacyStoreSyncObserver {

  private static final Logger LOGGER = Logger.getLogger(LegacyStoreSyncObserver.class);

  @Inject LegacyStoreManagerGateway legacyStoreManagerGateway;

  void onStoreChanged(@Observes(during = TransactionPhase.AFTER_SUCCESS) StoreChangedEvent event) {
    LOGGER.infof(
        "Store %s committed (id=%d), syncing to legacy system", event.type(), event.store().id);
    switch (event.type()) {
      case CREATED -> legacyStoreManagerGateway.createStoreOnLegacySystem(event.store());
      case UPDATED -> legacyStoreManagerGateway.updateStoreOnLegacySystem(event.store());
    }
  }
}
