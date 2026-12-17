package com.fulfilment.application.monolith.fulfilment;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** Creating, reading, deleting and moving links, and the three bonus rules. */
@QuarkusTest
class FulfilmentResourceTest extends FulfilmentTestBase {

  // ------------------------------------------------------------------ create / read / delete

  @Test
  void createsALinkAndFindsItWithEveryFilter() {
    long store = createStore();
    long product = createProduct();
    TestWarehouse warehouse = createWarehouse();

    long id =
        link(store, product, warehouse.code())
            .then()
            .statusCode(201)
            .body("storeId", equalTo((int) store))
            .body("productId", equalTo((int) product))
            .body("warehouseBusinessUnitCode", equalTo(warehouse.code()))
            .extract()
            .jsonPath()
            .getLong("id");

    given().get("/fulfilment/" + id).then().statusCode(200).body("id", equalTo((int) id));
    assertEquals(1, linkCount("storeId", store));
    assertEquals(1, linkCount("productId", product));
    assertEquals(1, linkCount("warehouseBusinessUnitCode", warehouse.code()));
  }

  @Test
  void rejectsADuplicateLink() {
    long store = createStore();
    long product = createProduct();
    TestWarehouse warehouse = createWarehouse();
    linkOk(store, product, warehouse.code());

    link(store, product, warehouse.code())
        .then()
        .statusCode(409)
        .body("error", containsString("already fulfils"));
    assertEquals(1, linkCount("storeId", store));
  }

  @Test
  void rejectsUnknownStoreProductOrWarehouseAndMissingFields() {
    long store = createStore();
    long product = createProduct();
    TestWarehouse warehouse = createWarehouse();

    link(999_999, product, warehouse.code()).then().statusCode(404);
    link(store, 999_999, warehouse.code()).then().statusCode(404);
    link(store, product, "NO-SUCH-WAREHOUSE").then().statusCode(404);
    given()
        .contentType(ContentType.JSON)
        .body(Map.of("storeId", store))
        .post("/fulfilment")
        .then()
        .statusCode(422);
  }

  @Test
  void rejectsALinkToAnArchivedWarehouse() {
    long store = createStore();
    long product = createProduct();
    TestWarehouse warehouse = createWarehouse();
    given().delete("/warehouse/" + warehouse.id()).then().statusCode(204);

    link(store, product, warehouse.code()).then().statusCode(404);
  }

  @Test
  void deletesALink() {
    long id = linkOk(createStore(), createProduct(), createWarehouse().code());

    given().delete("/fulfilment/" + id).then().statusCode(204);
    given().get("/fulfilment/" + id).then().statusCode(404);
    given().delete("/fulfilment/" + id).then().statusCode(404);
  }

  // ------------------------------------------------------------------ the three rules

  @Nested
  class Rules {

    @Test
    void rule1_aProductIsFulfilledByAtMostTwoWarehousesPerStore() {
      long store = createStore();
      long product = createProduct();
      linkOk(store, product, createWarehouse().code());
      linkOk(store, product, createWarehouse().code());

      link(store, product, createWarehouse().code())
          .then()
          .statusCode(409)
          .body("error", containsString("max 2"));
      assertEquals(2, linkCount("storeId", store), "the rejected link must not be stored");
    }

    @Test
    void rule1_appliesPerStore() {
      long product = createProduct();
      TestWarehouse w1 = createWarehouse();
      TestWarehouse w2 = createWarehouse();
      TestWarehouse w3 = createWarehouse();
      long storeA = createStore();
      long storeB = createStore();
      linkOk(storeA, product, w1.code());
      linkOk(storeA, product, w2.code());

      // a different store may still use a third warehouse for the same product
      linkOk(storeB, product, w3.code());
    }

    @Test
    void rule2_aStoreIsFulfilledByAtMostThreeWarehouses() {
      long store = createStore();
      linkOk(store, createProduct(), createWarehouse().code());
      linkOk(store, createProduct(), createWarehouse().code());
      linkOk(store, createProduct(), createWarehouse().code());

      link(store, createProduct(), createWarehouse().code())
          .then()
          .statusCode(409)
          .body("error", containsString("max 3"));
      assertEquals(3, linkCount("storeId", store));
    }

    @Test
    void rule2_moreProductsFromTheSameWarehousesAreFine() {
      long store = createStore();
      TestWarehouse w1 = createWarehouse();
      for (int i = 0; i < 4; i++) {
        linkOk(store, createProduct(), w1.code());
      }
      assertEquals(4, linkCount("storeId", store));
    }

    @Test
    void rule3_aWarehouseStoresAtMostFiveProductTypes() {
      TestWarehouse warehouse = createWarehouse();
      long store = createStore();
      for (int i = 0; i < 5; i++) {
        linkOk(store, createProduct(), warehouse.code());
      }

      link(createStore(), createProduct(), warehouse.code())
          .then()
          .statusCode(409)
          .body("error", containsString("max 5"));
      assertEquals(5, linkCount("warehouseBusinessUnitCode", warehouse.code()));
    }

    @Test
    void rule3_countsProductTypesNotLinks() {
      TestWarehouse warehouse = createWarehouse();
      long product = createProduct();
      // the same product for several stores is still one product type
      for (int i = 0; i < 6; i++) {
        linkOk(createStore(), product, warehouse.code());
      }
      assertEquals(6, linkCount("warehouseBusinessUnitCode", warehouse.code()));
    }
  }

  // ------------------------------------------------------------------ move links between stores

  @Nested
  class MoveStore {

    @Test
    void movesAllLinksAndMergesOnesTheTargetAlreadyHas() {
      long from = createStore();
      long to = createStore();
      long p1 = createProduct();
      long p2 = createProduct();
      TestWarehouse w = createWarehouse();
      linkOk(from, p1, w.code());
      linkOk(from, p2, w.code());
      linkOk(to, p1, w.code()); // duplicate of from/p1/w

      move(from, to)
          .then()
          .statusCode(200)
          .body("moved", equalTo(1))
          .body("merged", equalTo(1))
          .body("targetLinks.size()", equalTo(2));

      assertEquals(0, linkCount("storeId", from));
      assertEquals(
          List.of(to + "/" + p1 + "/" + w.code(), to + "/" + p2 + "/" + w.code()),
          describe(links("storeId", to)));
    }

    @Test
    void refusesAMoveThatBreaksRule1AndChangesNothing() {
      long from = createStore();
      long to = createStore();
      long product = createProduct();
      linkOk(to, product, createWarehouse().code());
      linkOk(to, product, createWarehouse().code());
      linkOk(from, product, createWarehouse().code());
      List<String> before = describe(links("storeId", from));

      move(from, to).then().statusCode(409).body("error", containsString("max 2"));

      assertEquals(before, describe(links("storeId", from)));
      assertEquals(2, linkCount("storeId", to));
    }

    @Test
    void refusesAMoveThatBreaksRule2() {
      long from = createStore();
      long to = createStore();
      linkOk(to, createProduct(), createWarehouse().code());
      linkOk(to, createProduct(), createWarehouse().code());
      linkOk(from, createProduct(), createWarehouse().code());
      linkOk(from, createProduct(), createWarehouse().code());

      move(from, to).then().statusCode(409).body("error", containsString("max 3"));
      assertEquals(2, linkCount("storeId", from));
    }

    @Test
    void validatesTheRequest() {
      long store = createStore();
      move(store, store).then().statusCode(422);
      move(store, 999_999).then().statusCode(404);
      given()
          .contentType(ContentType.JSON)
          .body(Map.of("fromStoreId", store))
          .post("/fulfilment/move-store")
          .then()
          .statusCode(422);
    }

    private io.restassured.response.Response move(long from, long to) {
      return given()
          .contentType(ContentType.JSON)
          .body(Map.of("fromStoreId", from, "toStoreId", to))
          .post("/fulfilment/move-store");
    }
  }
}
