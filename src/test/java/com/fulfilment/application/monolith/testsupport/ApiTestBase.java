package com.fulfilment.application.monolith.testsupport;

import static io.restassured.RestAssured.given;

import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;

/**
 * Helpers shared by the API tests (product, store, warehouse, fulfilment). They go through the
 * real HTTP API.
 *
 * <p>Every test creates its <b>own</b> stores, products and warehouses (unique names and codes), so
 * tests do not depend on each other or on the seed data. Warehouses created by a test are archived
 * (with {@code unlink=true}) after it, which frees their slot at the location for the next test:
 * archived warehouses do not count towards a location's limits.
 */
public abstract class ApiTestBase {

  /** Locations with free slots after the seed data, tried in order (capacity 1 fits all). */
  private static final List<String> LOCATIONS =
      List.of(
          "AMSTERDAM-002",
          "ZWOLLE-002",
          "EINDHOVEN-001",
          "AMSTERDAM-001",
          "HELMOND-001",
          "VETSBY-001");

  private static final AtomicInteger SEQUENCE = new AtomicInteger();

  private final List<String> createdWarehouseCodes = new ArrayList<>();

  public record TestWarehouse(long id, String code, String location) {}

  /** Registers a warehouse code created outside {@link #createWarehouse()} for clean-up. */
  protected void track(String code) {
    createdWarehouseCodes.add(code);
  }

  @AfterEach
  void archiveWarehousesCreatedByTheTest() {
    for (String code : createdWarehouseCodes) {
      Long activeId = activeWarehouseId(code);
      if (activeId != null) {
        given().queryParam("unlink", true).delete("/warehouse/" + activeId);
      }
    }
    createdWarehouseCodes.clear();
  }

  // ------------------------------------------------------------------ entities

  protected static String unique(String prefix) {
    return prefix + "-" + SEQUENCE.incrementAndGet() + "-" + UUID.randomUUID().toString().substring(0, 6);
  }

  protected static long createStore() {
    return given()
        .contentType(ContentType.JSON)
        .body(Map.of("name", unique("S"), "quantityProductsInStock", 1))
        .post("/store")
        .then()
        .statusCode(201)
        .extract()
        .jsonPath()
        .getLong("id");
  }

  protected static long createProduct() {
    return given()
        .contentType(ContentType.JSON)
        .body(Map.of("name", unique("P"), "stock", 1))
        .post("/product")
        .then()
        .statusCode(201)
        .extract()
        .jsonPath()
        .getLong("id");
  }

  /** Creates an active warehouse (capacity 1, stock 0) at the first location with a free slot. */
  protected TestWarehouse createWarehouse() {
    String code = unique("TW");
    for (String location : LOCATIONS) {
      Response response =
          given()
              .contentType(ContentType.JSON)
              .body(Map.of("businessUnitCode", code, "location", location, "capacity", 1, "stock", 0))
              .post("/warehouse");
      if (response.statusCode() == 201) {
        createdWarehouseCodes.add(code);
        return new TestWarehouse(
            Long.parseLong(response.jsonPath().getString("id")), code, location);
      }
    }
    throw new IllegalStateException("No location has room for another test warehouse");
  }

  protected static Long activeWarehouseId(String code) {
    List<Map<String, Object>> active = given().get("/warehouse").jsonPath().getList("$");
    return active.stream()
        .filter(w -> code.equals(w.get("businessUnitCode")))
        .map(w -> Long.valueOf(w.get("id").toString()))
        .findFirst()
        .orElse(null);
  }

  // ------------------------------------------------------------------ fulfilment links

  protected static Response link(long storeId, long productId, String warehouseCode) {
    return given()
        .contentType(ContentType.JSON)
        .body(
            Map.of(
                "storeId", storeId, "productId", productId, "warehouseBusinessUnitCode", warehouseCode))
        .post("/fulfilment");
  }

  /** Creates a link and asserts it was accepted. */
  protected static long linkOk(long storeId, long productId, String warehouseCode) {
    return link(storeId, productId, warehouseCode)
        .then()
        .statusCode(201)
        .extract()
        .jsonPath()
        .getLong("id");
  }

  protected static List<Map<String, Object>> links(String filterName, Object filterValue) {
    return given().queryParam(filterName, filterValue).get("/fulfilment").jsonPath().getList("$");
  }

  protected static int linkCount(String filterName, Object filterValue) {
    return links(filterName, filterValue).size();
  }

  /** "storeId/productId/warehouseCode" for each link, handy for exact assertions. */
  protected static List<String> describe(List<Map<String, Object>> links) {
    return links.stream()
        .map(l -> l.get("storeId") + "/" + l.get("productId") + "/" + l.get("warehouseBusinessUnitCode"))
        .sorted()
        .toList();
  }

  protected static JsonPath json(Response response) {
    return response.then().extract().jsonPath();
  }

  // ------------------------------------------------------------------ concurrency

  /**
   * Runs {@code n} copies of {@code call} released at the same instant and returns their HTTP
   * statuses. Fails if any call takes longer than 60 s (e.g. a deadlock).
   */
  protected static List<Integer> burst(int n, Callable<Integer> call) throws Exception {
    List<Callable<Integer>> calls = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      calls.add(call);
    }
    return burst(calls);
  }

  /** Runs all calls released at the same instant and returns their HTTP statuses, in order. */
  protected static List<Integer> burst(List<Callable<Integer>> calls) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(calls.size());
    try {
      CountDownLatch start = new CountDownLatch(1);
      List<Future<Integer>> futures = new ArrayList<>();
      for (Callable<Integer> call : calls) {
        futures.add(
            pool.submit(
                () -> {
                  start.await();
                  return call.call();
                }));
      }
      start.countDown();
      List<Integer> statuses = new ArrayList<>();
      for (Future<Integer> future : futures) {
        statuses.add(future.get(60, TimeUnit.SECONDS));
      }
      return statuses;
    } finally {
      pool.shutdownNow();
    }
  }

  protected static long count(List<Integer> statuses, int status) {
    return statuses.stream().filter(s -> s == status).count();
  }
}
