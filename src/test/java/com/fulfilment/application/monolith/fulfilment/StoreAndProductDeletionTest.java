package com.fulfilment.application.monolith.fulfilment;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.quarkus.test.junit.QuarkusTest;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** Deleting a store or a product that still has fulfilment links asks first. */
@QuarkusTest
class StoreAndProductDeletionTest extends FulfilmentTestBase {

  @Nested
  class DeleteStore {

    @Test
    void asksWhatToDoWithTheLinksAndDeletesNothing() {
      long store = createStore();
      long otherStore = createStore();
      linkOk(store, createProduct(), createWarehouse().code());

      given()
          .delete("/store/" + store)
          .then()
          .statusCode(409)
          .body("decisionRequired", equalTo(true))
          .body("error", containsString("Nothing was deleted"))
          .body("affectedFulfilments", hasSize(1))
          .body("candidateStores.id", hasItem((int) otherStore))
          .body("candidateStores.id", not(hasItem((int) store)))
          .body("options.request", hasItem("DELETE /store/" + store + "?unlink=true"));

      given().get("/store/" + store).then().statusCode(200);
      assertEquals(1, linkCount("storeId", store));
    }

    @Test
    void reassignToMovesTheLinksToTheOtherStoreAndDeletes() {
      long store = createStore();
      long target = createStore();
      long product = createProduct();
      TestWarehouse warehouse = createWarehouse();
      linkOk(store, product, warehouse.code());

      given().queryParam("reassignTo", target).delete("/store/" + store).then().statusCode(204);

      given().get("/store/" + store).then().statusCode(404);
      assertEquals(
          List.of(target + "/" + product + "/" + warehouse.code()),
          describe(links("storeId", target)));
    }

    @Test
    void reassignThatWouldBreakARuleIsRefusedAndNothingChanges() {
      long store = createStore();
      long target = createStore();
      long product = createProduct();
      linkOk(target, product, createWarehouse().code());
      linkOk(target, product, createWarehouse().code());
      linkOk(store, product, createWarehouse().code()); // would be the 3rd warehouse (rule 1)

      given()
          .queryParam("reassignTo", target)
          .delete("/store/" + store)
          .then()
          .statusCode(409)
          .body("error", containsString("max 2"));

      given().get("/store/" + store).then().statusCode(200);
      assertEquals(1, linkCount("storeId", store));
      assertEquals(2, linkCount("storeId", target));
    }

    @Test
    void unlinkRemovesTheLinksAndDeletes() {
      long store = createStore();
      linkOk(store, createProduct(), createWarehouse().code());

      given().queryParam("unlink", true).delete("/store/" + store).then().statusCode(204);

      given().get("/store/" + store).then().statusCode(404);
      assertEquals(0, linkCount("storeId", store));
    }

    @Test
    void aStoreWithoutLinksIsDeletedWithoutAsking() {
      long store = createStore();
      given().delete("/store/" + store).then().statusCode(204);
    }

    @Test
    void rejectsInvalidDecisions() {
      long store = createStore();
      linkOk(store, createProduct(), createWarehouse().code());
      long other = createStore();

      given()
          .queryParam("reassignTo", other)
          .queryParam("unlink", true)
          .delete("/store/" + store)
          .then()
          .statusCode(400);
      given().queryParam("reassignTo", store).delete("/store/" + store).then().statusCode(400);
      given().queryParam("reassignTo", 999_999).delete("/store/" + store).then().statusCode(400);
      given().get("/store/" + store).then().statusCode(200);
    }
  }

  @Nested
  class DeleteProduct {

    @Test
    void asksWhatToDoWithTheLinksAndDeletesNothing() {
      long product = createProduct();
      long otherProduct = createProduct();
      linkOk(createStore(), product, createWarehouse().code());

      given()
          .delete("/product/" + product)
          .then()
          .statusCode(409)
          .body("decisionRequired", equalTo(true))
          .body("affectedFulfilments", hasSize(1))
          .body("candidateProducts.id", hasItem((int) otherProduct))
          .body("candidateProducts.id", not(hasItem((int) product)));

      given().get("/product/" + product).then().statusCode(200);
      assertEquals(1, linkCount("productId", product));
    }

    @Test
    void reassignToMovesTheLinksToTheOtherProductAndDeletes() {
      long product = createProduct();
      long target = createProduct();
      long store = createStore();
      TestWarehouse warehouse = createWarehouse();
      linkOk(store, product, warehouse.code());

      given().queryParam("reassignTo", target).delete("/product/" + product).then().statusCode(204);

      given().get("/product/" + product).then().statusCode(404);
      assertEquals(
          List.of(store + "/" + target + "/" + warehouse.code()),
          describe(links("productId", target)));
    }

    @Test
    void reassignMergesLinksThatAlreadyExistForTheTargetProduct() {
      long product = createProduct();
      long target = createProduct();
      long store = createStore();
      TestWarehouse warehouse = createWarehouse();
      linkOk(store, product, warehouse.code());
      linkOk(store, target, warehouse.code());

      given().queryParam("reassignTo", target).delete("/product/" + product).then().statusCode(204);

      assertEquals(1, linkCount("storeId", store));
    }

    @Test
    void reassignThatWouldBreakRule1IsRefusedAndNothingChanges() {
      long product = createProduct();
      long target = createProduct();
      long store = createStore();
      linkOk(store, target, createWarehouse().code());
      linkOk(store, target, createWarehouse().code());
      linkOk(store, product, createWarehouse().code());

      given()
          .queryParam("reassignTo", target)
          .delete("/product/" + product)
          .then()
          .statusCode(409)
          .body("error", containsString("Nothing was deleted"));

      given().get("/product/" + product).then().statusCode(200);
      assertEquals(1, linkCount("productId", product));
    }

    @Test
    void unlinkRemovesTheLinksAndDeletes() {
      long product = createProduct();
      linkOk(createStore(), product, createWarehouse().code());

      given().queryParam("unlink", true).delete("/product/" + product).then().statusCode(204);

      given().get("/product/" + product).then().statusCode(404);
      assertEquals(0, linkCount("productId", product));
    }

    @Test
    void aProductWithoutLinksIsDeletedWithoutAsking() {
      long product = createProduct();
      given().delete("/product/" + product).then().statusCode(204);
    }

    @Test
    void rejectsInvalidDecisions() {
      long product = createProduct();
      linkOk(createStore(), product, createWarehouse().code());

      given().queryParam("reassignTo", product).delete("/product/" + product).then().statusCode(400);
      given().queryParam("reassignTo", 999_999).delete("/product/" + product).then().statusCode(400);
      given()
          .queryParam("reassignTo", createProduct())
          .queryParam("unlink", true)
          .delete("/product/" + product)
          .then()
          .statusCode(400);
      given().get("/product/" + product).then().statusCode(200);
    }
  }
}
