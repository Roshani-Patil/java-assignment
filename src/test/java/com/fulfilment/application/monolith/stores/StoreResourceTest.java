package com.fulfilment.application.monolith.stores;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fulfilment.application.monolith.stores.RecordingLegacyStoreManagerGateway.Call;
import com.fulfilment.application.monolith.testsupport.ApiTestBase;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@QuarkusTest
class StoreResourceTest extends ApiTestBase {

  @Inject RecordingLegacyStoreManagerGateway legacy;

  // ------------------------------------------------------------------ read

  @Test
  void listsStoresSortedByName() {
    String b = unique("B-store");
    String a = unique("A-store");
    post(Map.of("name", b, "quantityProductsInStock", 1)).then().statusCode(201);
    post(Map.of("name", a, "quantityProductsInStock", 1)).then().statusCode(201);

    List<String> names = given().get("/store").jsonPath().getList("name");
    assertTrue(names.indexOf(a) < names.indexOf(b));
  }

  @Test
  void getsAStoreByIdAndUnknownIs404() {
    given().get("/store/1").then().statusCode(200).body("name", equalTo("TONSTAD"));
    given().get("/store/999999").then().statusCode(404);
  }

  // ------------------------------------------------------------------ create

  @Nested
  class Create {

    @Test
    void createsAStore() {
      String name = unique("S");
      post(Map.of("name", name, "quantityProductsInStock", 4))
          .then()
          .statusCode(201)
          .body("id", notNullValue())
          .body("name", equalTo(name))
          .body("quantityProductsInStock", equalTo(4));
    }

    @Test
    void validatesTheRequest() {
      post(Map.of("id", 777, "name", unique("S"), "quantityProductsInStock", 1))
          .then()
          .statusCode(422)
          .body("error", containsString("Id was invalidly set"));
      post(Map.of("quantityProductsInStock", 1)).then().statusCode(422);
      post(Map.of("name", " ", "quantityProductsInStock", 1)).then().statusCode(422);
      post(Map.of("name", "x".repeat(41), "quantityProductsInStock", 1)).then().statusCode(422);
      post(Map.of("name", unique("S"), "quantityProductsInStock", -1)).then().statusCode(422);
    }

    @Test
    void rejectsADuplicateName() {
      post(Map.of("name", "KALLAX", "quantityProductsInStock", 1))
          .then()
          .statusCode(409)
          .body("error", containsString("already exists"));
    }

    @Test
    void simultaneousCreatesWithTheSameNameCreateOneStore() throws Exception {
      String name = unique("S");
      List<Integer> statuses =
          burst(10, () -> post(Map.of("name", name, "quantityProductsInStock", 1)).statusCode());

      assertEquals(1, count(statuses, 201), statuses.toString());
      assertEquals(9, count(statuses, 409), statuses.toString());
      assertEquals(1, legacy.callsForName(name).size(), "legacy told once, for the one commit");
    }
  }

  // ------------------------------------------------------------------ legacy system sync

  @Nested
  class LegacySync {

    @Test
    void createIsSentToTheLegacySystemOnlyAfterItIsCommitted() {
      long id = createStore(3);

      List<Call> calls = legacy.callsFor(id);
      assertEquals(1, calls.size());
      assertEquals("create", calls.get(0).operation());
      assertEquals(3, calls.get(0).quantity());
      assertTrue(calls.get(0).committedWhenCalled(), "data was already committed");
    }

    @Test
    void putIsSentAfterCommitWithTheSavedValues() {
      long id = createStore(3);
      String newName = unique("S");
      put(id, Map.of("name", newName, "quantityProductsInStock", 8)).then().statusCode(200);

      Call update = legacy.callsFor(id).get(1);
      assertEquals("update", update.operation());
      assertEquals(newName, update.name());
      assertEquals(8, update.quantity());
      assertTrue(update.committedWhenCalled());
    }

    @Test
    void patchIsSentAfterCommitWithTheWholeStore() {
      long id = createStore(3);
      patch(id, Map.of("quantityProductsInStock", 9)).then().statusCode(200);

      Call update = legacy.callsFor(id).get(1);
      assertEquals(9, update.quantity());
      assertTrue(update.name() != null && update.committedWhenCalled());
    }

    @Test
    void rejectedChangesAreNeverSent() {
      long id = createStore(3);
      put(id, Map.of("name", "KALLAX", "quantityProductsInStock", 1)).then().statusCode(409);
      put(id, Map.of("name", unique("S"), "quantityProductsInStock", -1)).then().statusCode(422);
      patch(id, Map.of()).then().statusCode(422);
      patch(id, Map.of("name", "TONSTAD")).then().statusCode(409);

      assertEquals(1, legacy.callsFor(id).size(), "only the original create");
    }

    @Test
    void namesShorterThanThreeCharactersAreSyncedToo() {
      // the legacy gateway used the name as temp-file prefix, which needs >= 3 characters
      String name = "" + (char) ('A' + ThreadLocalRandom.current().nextInt(26))
          + (char) ('A' + ThreadLocalRandom.current().nextInt(26));
      Response response = post(Map.of("name", name, "quantityProductsInStock", 1));
      if (response.statusCode() == 409) {
        return; // that 2-letter name already exists from an earlier run of this test
      }
      response.then().statusCode(201);
      assertEquals(1, legacy.callsForName(name).size());
    }
  }

  // ------------------------------------------------------------------ PUT

  @Nested
  class Update {

    @Test
    void replacesNameAndQuantity() {
      long id = createStore(3);
      String name = unique("S");
      put(id, Map.of("name", name, "quantityProductsInStock", 0))
          .then()
          .statusCode(200)
          .body("name", equalTo(name))
          .body("quantityProductsInStock", equalTo(0));
    }

    @Test
    void keepingItsOwnNameIsAllowed() {
      String name = unique("S");
      long id = post(Map.of("name", name, "quantityProductsInStock", 1)).jsonPath().getLong("id");
      put(id, Map.of("name", name, "quantityProductsInStock", 2)).then().statusCode(200);
    }

    @Test
    void validatesTheRequest() {
      long id = createStore(3);
      put(id, Map.of("quantityProductsInStock", 1)).then().statusCode(422);
      put(id, Map.of("name", "KALLAX", "quantityProductsInStock", 1)).then().statusCode(409);
      put(id, Map.of("name", unique("S"), "quantityProductsInStock", -1)).then().statusCode(422);
      put(999999, Map.of("name", unique("S"), "quantityProductsInStock", 1)).then().statusCode(404);
    }
  }

  // ------------------------------------------------------------------ PATCH

  @Nested
  class Patch {

    @Test
    void changesOnlyTheQuantity() {
      String name = unique("S");
      long id = post(Map.of("name", name, "quantityProductsInStock", 3)).jsonPath().getLong("id");

      patch(id, Map.of("quantityProductsInStock", 7))
          .then()
          .statusCode(200)
          .body("name", equalTo(name))
          .body("quantityProductsInStock", equalTo(7));
    }

    @Test
    void changesOnlyTheName() {
      long id = createStore(3);
      String name = unique("S");

      patch(id, Map.of("name", name))
          .then()
          .statusCode(200)
          .body("name", equalTo(name))
          .body("quantityProductsInStock", equalTo(3));
    }

    @Test
    void aStoreWithZeroStockCanStillBePatched() {
      // regression: PATCH used to skip the quantity whenever the stored value was 0
      long id = createStore(3);
      patch(id, Map.of("quantityProductsInStock", 0)).then().body("quantityProductsInStock", equalTo(0));
      patch(id, Map.of("quantityProductsInStock", 12)).then().body("quantityProductsInStock", equalTo(12));
    }

    @Test
    void validatesTheRequest() {
      long id = createStore(3);
      patch(id, Map.of()).then().statusCode(422);
      patch(id, Map.of("name", "KALLAX")).then().statusCode(409);
      patch(id, Map.of("name", "  ")).then().statusCode(422);
      patch(id, Map.of("quantityProductsInStock", -2)).then().statusCode(422);
      patch(999999, Map.of("quantityProductsInStock", 1)).then().statusCode(404);
    }
  }

  // ------------------------------------------------------------------ DELETE

  @Test
  void deletesAStoreWithoutLinks() {
    long id = createStore(1);
    given().delete("/store/" + id).then().statusCode(204);
    given().get("/store/" + id).then().statusCode(404);
    given().delete("/store/" + id).then().statusCode(404);
  }

  // ------------------------------------------------------------------ helpers

  private static long createStore(int quantity) {
    return post(Map.of("name", unique("S"), "quantityProductsInStock", quantity))
        .then()
        .statusCode(201)
        .extract()
        .jsonPath()
        .getLong("id");
  }

  private static Response post(Map<String, ?> body) {
    return given().contentType(ContentType.JSON).body(body).post("/store");
  }

  private static Response put(long id, Map<String, ?> body) {
    return given().contentType(ContentType.JSON).body(body).put("/store/" + id);
  }

  private static Response patch(long id, Map<String, ?> body) {
    return given().contentType(ContentType.JSON).body(body).patch("/store/" + id);
  }
}
