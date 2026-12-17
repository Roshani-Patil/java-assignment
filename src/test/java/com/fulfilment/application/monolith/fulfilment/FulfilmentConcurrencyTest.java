package com.fulfilment.application.monolith.fulfilment;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.Test;

/**
 * Simultaneous requests must not slip past the rules. Every request of a burst waits on a latch and
 * they are released at the same instant; afterwards the stored data must respect every limit, and
 * no request may fail with a 5xx or hang (deadlock).
 */
@QuarkusTest
class FulfilmentConcurrencyTest extends FulfilmentTestBase {

  private static final int BURST = 10;

  @Test
  void simultaneousLinksToOneWarehouseNeverExceedFiveProductTypes() throws Exception {
    TestWarehouse warehouse = createWarehouse();
    long store = createStore();
    List<Long> products = new ArrayList<>();
    for (int i = 0; i < BURST; i++) {
      products.add(createProduct());
    }

    List<Integer> statuses =
        burst(products.stream().map(p -> (Callable<Integer>) () -> linkStatus(store, p, warehouse.code())).toList());

    assertEquals(5, count(statuses, 201), "exactly 5 accepted: " + statuses);
    assertEquals(BURST - 5, count(statuses, 409), "the rest rejected: " + statuses);
    assertEquals(5, linkCount("warehouseBusinessUnitCode", warehouse.code()));
  }

  @Test
  void simultaneousIdenticalLinksAreStoredOnce() throws Exception {
    TestWarehouse warehouse = createWarehouse();
    long store = createStore();
    long product = createProduct();

    List<Callable<Integer>> calls = new ArrayList<>();
    for (int i = 0; i < BURST; i++) {
      calls.add(() -> linkStatus(store, product, warehouse.code()));
    }
    List<Integer> statuses = burst(calls);

    assertEquals(1, count(statuses, 201), statuses.toString());
    assertEquals(BURST - 1, count(statuses, 409), statuses.toString());
    assertEquals(1, linkCount("storeId", store));
  }

  @Test
  void simultaneousLinksForOneStoreNeverExceedThreeWarehouses() throws Exception {
    long store = createStore();
    List<Callable<Integer>> calls = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      String code = createWarehouse().code();
      long product = createProduct();
      calls.add(() -> linkStatus(store, product, code));
    }
    List<Integer> statuses = burst(calls);

    assertEquals(3, count(statuses, 201), statuses.toString());
    assertEquals(3, linkCount("storeId", store));
  }

  @Test
  void simultaneousArchiveDecisionsAreAppliedOnce() throws Exception {
    TestWarehouse warehouse = createWarehouse();
    TestWarehouse targetA = createWarehouse();
    TestWarehouse targetB = createWarehouse();
    long store = createStore();
    linkOk(store, createProduct(), warehouse.code());

    List<Callable<Integer>> calls = new ArrayList<>();
    for (int i = 0; i < BURST; i++) {
      String target = (i % 2 == 0 ? targetA : targetB).code();
      calls.add(
          () ->
              given()
                  .queryParam("reassignTo", target)
                  .delete("/warehouse/" + warehouse.id())
                  .statusCode());
    }
    List<Integer> statuses = burst(calls);

    assertEquals(1, count(statuses, 204), "archived exactly once: " + statuses);
    assertEquals(BURST - 1, count(statuses, 409), statuses.toString());
    assertEquals(0, linkCount("warehouseBusinessUnitCode", warehouse.code()));
    assertEquals(1, linkCount("storeId", store), "the link moved to exactly one target");
  }

  @Test
  void opposingStoreMovesAndNewLinksDoNotDeadlockOrBreakRules() throws Exception {
    long storeA = createStore();
    long storeB = createStore();
    List<String> warehouses = List.of(createWarehouse().code(), createWarehouse().code());
    List<Long> products = List.of(createProduct(), createProduct());

    List<Callable<Integer>> calls = new ArrayList<>();
    for (int round = 0; round < 3; round++) {
      for (long store : List.of(storeA, storeB)) {
        for (long product : products) {
          for (String code : warehouses) {
            calls.add(() -> linkStatus(store, product, code));
          }
        }
      }
      calls.add(() -> moveStatus(storeA, storeB));
      calls.add(() -> moveStatus(storeB, storeA));
    }
    List<Integer> statuses = burst(calls);

    assertTrue(statuses.stream().allMatch(s -> s < 500), "no server errors: " + statuses);
    for (long store : List.of(storeA, storeB)) {
      List<Map<String, Object>> links = links("storeId", store);
      long warehousesForStore =
          links.stream().map(l -> l.get("warehouseBusinessUnitCode")).distinct().count();
      assertTrue(warehousesForStore <= 3, "rule 2 holds for store " + store);
      for (long product : products) {
        long forProduct =
            links.stream()
                .filter(l -> ((Number) l.get("productId")).longValue() == product)
                .count();
        assertTrue(forProduct <= 2, "rule 1 holds for store " + store + ", product " + product);
      }
    }
  }

  // ------------------------------------------------------------------ helpers

  private static int linkStatus(long store, long product, String code) {
    return link(store, product, code).statusCode();
  }

  private static int moveStatus(long from, long to) {
    return given()
        .contentType(ContentType.JSON)
        .body(Map.of("fromStoreId", from, "toStoreId", to))
        .post("/fulfilment/move-store")
        .statusCode();
  }
}
