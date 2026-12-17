package com.fulfilment.application.monolith.common;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

/**
 * Database rules that JPA annotations cannot express, created at start-up in every profile.
 *
 * <p>{@code warehouse_active_bu_code_uq}: at most one <b>active</b> warehouse per business unit
 * code. Archived rows keep their code as history (that is how replacement works), so a plain unique
 * constraint is impossible; a partial unique index is. It is a safety net behind the application's
 * locks: if two requests ever slipped through, the database still rejects the second.
 *
 * <p>{@code IF NOT EXISTS} makes this safe to run on every start, also against a production database
 * whose schema is kept with {@code DB_SCHEMA_GENERATION=update}.
 */
@ApplicationScoped
public class DatabaseSafetyNet {

  private static final Logger LOGGER = Logger.getLogger(DatabaseSafetyNet.class);

  @Inject EntityManager entityManager;

  @Transactional
  void onStart(@Observes StartupEvent event) {
    entityManager
        .createNativeQuery(
            "CREATE UNIQUE INDEX IF NOT EXISTS warehouse_active_bu_code_uq"
                + " ON warehouse (businessUnitCode) WHERE archivedAt IS NULL")
        .executeUpdate();
    LOGGER.info("Database safety net ready: one active warehouse per business unit code");
  }
}
