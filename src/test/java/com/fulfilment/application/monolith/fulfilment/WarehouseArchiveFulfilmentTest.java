package com.fulfilment.application.monolith.fulfilment;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * What happens to fulfilment links when their warehouse is replaced or archived. Links point to the
 * business unit code: a replacement keeps them, a plain archive asks what to do.
 */
@QuarkusTest
class WarehouseArchiveFulfilmentTest extends FulfilmentTestBase {

  @Test
  void replacementKeepsTheLinksBecauseTheyPointToTheBusinessUnitCode() {
    TestWarehouse warehouse = createWarehouse();
    long store = createStore();
    long product = createProduct();
    linkOk(store, product, warehouse.code());

    given()
        .contentType(ContentType.JSON)
        .body(Map.of("location", warehouse.location(), "capacity", 1, "stock", 0))
        .post("/warehouse/" + warehouse.code() + "/replacement")
        .then()
        .statusCode(200);

    Long newId = activeWarehouseId(warehouse.code());
    assertNotEquals(warehouse.id(), newId, "replacement creates a new warehouse row");
    assertEquals(
        List.of(store + "/" + product + "/" + warehouse.code()),
        describe(links("warehouseBusinessUnitCode", warehouse.code())));
  }

  @Test
  void archivingAWarehouseWithLinksAsksWhatToDoAndArchivesNothing() {
    TestWarehouse warehouse = createWarehouse();
    TestWarehouse other = createWarehouse();
    long store = createStore();
    linkOk(store, createProduct(), warehouse.code());
    linkOk(store, createProduct(), warehouse.code());

    given()
        .delete("/warehouse/" + warehouse.id())
        .then()
        .statusCode(409)
        .body("decisionRequired", equalTo(true))
        .body("error", containsString("Nothing was archived"))
        .body("affectedFulfilments", hasSize(2))
        .body("candidateWarehouses", hasItem(other.code()))
        .body("candidateWarehouses", not(hasItem(warehouse.code())))
        .body("options.request", hasItem(containsString("reassignTo=")))
        .body("options.request", hasItem(containsString("unlink=true")));

    assertEquals(warehouse.id(), activeWarehouseId(warehouse.code()), "still active");
    assertEquals(2, linkCount("warehouseBusinessUnitCode", warehouse.code()));
  }

  @Test
  void reassignMovesTheLinksToTheTargetWarehouseAndArchives() {
    TestWarehouse warehouse = createWarehouse();
    TestWarehouse target = createWarehouse();
    long store = createStore();
    long product = createProduct();
    linkOk(store, product, warehouse.code());

    given()
        .queryParam("reassignTo", target.code())
        .delete("/warehouse/" + warehouse.id())
        .then()
        .statusCode(204);

    assertNull(activeWarehouseId(warehouse.code()), "archived");
    assertEquals(0, linkCount("warehouseBusinessUnitCode", warehouse.code()));
    assertEquals(
        List.of(store + "/" + product + "/" + target.code()),
        describe(links("warehouseBusinessUnitCode", target.code())));
  }

  @Test
  void reassignMergesLinksTheTargetAlreadyHas() {
    TestWarehouse warehouse = createWarehouse();
    TestWarehouse target = createWarehouse();
    long store = createStore();
    long product = createProduct();
    linkOk(store, product, warehouse.code());
    linkOk(store, product, target.code());

    given()
        .queryParam("reassignTo", target.code())
        .delete("/warehouse/" + warehouse.id())
        .then()
        .statusCode(204);

    assertEquals(1, linkCount("storeId", store), "the two links became one");
  }

  @Test
  void reassignThatWouldBreakRule3IsRefusedAndNothingChanges() {
    TestWarehouse warehouse = createWarehouse();
    TestWarehouse full = createWarehouse();
    long store = createStore();
    for (int i = 0; i < 5; i++) {
      linkOk(store, createProduct(), full.code());
    }
    linkOk(createStore(), createProduct(), warehouse.code()); // a 6th product type

    given()
        .queryParam("reassignTo", full.code())
        .delete("/warehouse/" + warehouse.id())
        .then()
        .statusCode(409)
        .body("error", containsString("max 5"))
        .body("error", containsString("Nothing was archived"));

    assertEquals(warehouse.id(), activeWarehouseId(warehouse.code()), "still active");
    assertEquals(1, linkCount("warehouseBusinessUnitCode", warehouse.code()));
    assertEquals(5, linkCount("warehouseBusinessUnitCode", full.code()));
  }

  @Test
  void unlinkRemovesTheLinksAndArchives() {
    TestWarehouse warehouse = createWarehouse();
    long store = createStore();
    linkOk(store, createProduct(), warehouse.code());

    given().queryParam("unlink", true).delete("/warehouse/" + warehouse.id()).then().statusCode(204);

    assertNull(activeWarehouseId(warehouse.code()));
    assertEquals(0, linkCount("storeId", store));
  }

  @Test
  void aWarehouseWithoutLinksIsArchivedWithoutAsking() {
    TestWarehouse warehouse = createWarehouse();

    given().delete("/warehouse/" + warehouse.id()).then().statusCode(204);
    assertNull(activeWarehouseId(warehouse.code()));
  }

  @Test
  void rejectsInvalidDecisions() {
    TestWarehouse warehouse = createWarehouse();
    TestWarehouse other = createWarehouse();
    linkOk(createStore(), createProduct(), warehouse.code());
    String path = "/warehouse/" + warehouse.id();

    given()
        .queryParam("reassignTo", other.code())
        .queryParam("unlink", true)
        .delete(path)
        .then()
        .statusCode(400);
    given().queryParam("reassignTo", warehouse.code()).delete(path).then().statusCode(400);
    given().queryParam("reassignTo", "NO-SUCH-WAREHOUSE").delete(path).then().statusCode(400);

    assertNotNull(activeWarehouseId(warehouse.code()), "none of them archived it");
    assertEquals(1, linkCount("warehouseBusinessUnitCode", warehouse.code()));
  }

  @Test
  void reassigningToAnArchivedWarehouseIsRejected() {
    TestWarehouse warehouse = createWarehouse();
    TestWarehouse archived = createWarehouse();
    given().delete("/warehouse/" + archived.id()).then().statusCode(204);
    linkOk(createStore(), createProduct(), warehouse.code());

    given()
        .queryParam("reassignTo", archived.code())
        .delete("/warehouse/" + warehouse.id())
        .then()
        .statusCode(400);
    assertNotNull(activeWarehouseId(warehouse.code()));
  }
}
