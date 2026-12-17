package com.fulfilment.application.monolith.warehouses.adapters.database;

import com.fulfilment.application.monolith.common.InputRules;
import com.fulfilment.application.monolith.warehouses.domain.ports.WarehouseLocks;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;

/**
 * {@link WarehouseLocks} backed by PostgreSQL transaction-scoped advisory locks.
 *
 * <p>Advisory locks lock a <i>key</i> rather than a row, so they also protect checks on data that
 * does not exist yet (a business unit code nobody has used, an empty location). {@code
 * pg_advisory_xact_lock} is released automatically when the transaction commits or rolls back.
 *
 * <p>The two-int form keeps codes and locations in separate key spaces. {@code hashtext} may map two
 * different keys to the same number; that only makes them wait for each other, it never lets two
 * changes on the same key run at once.
 */
@ApplicationScoped
public class PostgresWarehouseLocks implements WarehouseLocks {

  private static final int BUSINESS_UNIT_CODE_SPACE = 1001;
  private static final int LOCATION_SPACE = 1002;
  private static final int STORE_SPACE = 1003;
  private static final int PRODUCT_SPACE = 1004;
  /** Lock waits at least this long are logged at INFO. */
  private static final long SLOW_LOCK_MS = 200;

  private static final Logger LOGGER = Logger.getLogger(PostgresWarehouseLocks.class);

  @Inject EntityManager entityManager;

  @Override
  @Transactional(Transactional.TxType.MANDATORY)
  public void lockBusinessUnitCode(String businessUnitCode) {
    lock(BUSINESS_UNIT_CODE_SPACE, businessUnitCode);
  }

  @Override
  @Transactional(Transactional.TxType.MANDATORY)
  public void lockLocation(String location) {
    lock(LOCATION_SPACE, location);
  }

  @Override
  @Transactional(Transactional.TxType.MANDATORY)
  public void lockProduct(Long productId) {
    lock(PRODUCT_SPACE, String.valueOf(productId));
  }

  @Override
  @Transactional(Transactional.TxType.MANDATORY)
  public void lockStore(Long storeId) {
    lock(STORE_SPACE, String.valueOf(storeId));
  }

  private void lock(int space, String key) {
    long start = System.nanoTime();
    // wrapped in a sub-select so the query returns a plain integer instead of 'void'
    entityManager
        .createNativeQuery("select 1 from (select pg_advisory_xact_lock(?1, hashtext(?2))) l")
        .setParameter(1, space)
        .setParameter(2, key)
        .getSingleResult();
    long waitedMs = (System.nanoTime() - start) / 1_000_000;
    // a long wait means another request was changing the same code/location/store/product
    if (waitedMs >= SLOW_LOCK_MS) {
      LOGGER.infof("Waited %d ms for the %s lock on %s", waitedMs, spaceName(space), InputRules.forLog(key));
    } else {
      LOGGER.debugf("Locked %s %s (%d ms)", spaceName(space), InputRules.forLog(key), waitedMs);
    }
  }

  private static String spaceName(int space) {
    return switch (space) {
      case BUSINESS_UNIT_CODE_SPACE -> "business unit code";
      case LOCATION_SPACE -> "location";
      case STORE_SPACE -> "store";
      case PRODUCT_SPACE -> "product";
      default -> "key space " + space;
    };
  }
}
