package com.fulfilment.application.monolith.stores;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.Mock;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Test replacement for the legacy gateway ({@code @Mock} makes it the bean every test uses).
 *
 * <p>For each call it records what was sent and whether that data was <b>already committed</b>: it
 * looks the store up from a brand-new transaction, which can only see committed rows. This is how
 * the tests prove the legacy system is only told about changes after they are in the database.
 */
@Mock
@ApplicationScoped
public class RecordingLegacyStoreManagerGateway extends LegacyStoreManagerGateway {

  /** One call to the legacy system. */
  public record Call(
      String operation, Long id, String name, int quantity, boolean committedWhenCalled) {}

  private final List<Call> calls = new CopyOnWriteArrayList<>();

  @Override
  public void createStoreOnLegacySystem(Store store) {
    record("create", store);
  }

  @Override
  public void updateStoreOnLegacySystem(Store store) {
    record("update", store);
  }

  private void record(String operation, Store store) {
    boolean committed =
        QuarkusTransaction.requiringNew()
            .call(
                () -> {
                  Store stored = Store.findById(store.id);
                  return stored != null
                      && stored.name.equals(store.name)
                      && stored.quantityProductsInStock == store.quantityProductsInStock;
                });
    calls.add(new Call(operation, store.id, store.name, store.quantityProductsInStock, committed));
  }

  public List<Call> callsFor(Long storeId) {
    return calls.stream().filter(c -> c.id().equals(storeId)).toList();
  }

  public List<Call> callsForName(String name) {
    return calls.stream().filter(c -> c.name().equals(name)).toList();
  }
}
