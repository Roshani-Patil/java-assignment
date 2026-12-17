package com.fulfilment.application.monolith.warehouses;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fulfilment.application.monolith.testsupport.ApiTestBase;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Warehouse API: list, get, create, replace and archive, with every validation rule.
 *
 * <p>Location limits used below (see LocationGateway): HELMOND-001 max 1 warehouse / 45 capacity,
 * ZWOLLE-002 max 2 / 50, AMSTERDAM-002 max 3 / 75, EINDHOVEN-001 max 2 / 70. Every warehouse a test
 * creates is archived afterwards, so each test starts with these locations empty.
 */
@QuarkusTest
class WarehouseResourceTest extends ApiTestBase {

  // ------------------------------------------------------------------ read

  @Nested
  class Read {

    @Test
    void listsActiveWarehousesWithTheirId() {
      given()
          .get("/warehouse")
          .then()
          .statusCode(200)
          .body("businessUnitCode", hasItem("MWH.001"))
          .body("id", not(hasItem((String) null)));
    }

    @Test
    void getsAWarehouseById() {
      long id = createOk(code(), "HELMOND-001", 10, 2);
      given()
          .get("/warehouse/" + id)
          .then()
          .statusCode(200)
          .body("location", equalTo("HELMOND-001"))
          .body("capacity", equalTo(10))
          .body("stock", equalTo(2));
    }

    @Test
    void unknownOrNonNumericIdIs404() {
      given().get("/warehouse/999999").then().statusCode(404);
      given().get("/warehouse/not-a-number").then().statusCode(404);
    }

    @Test
    void archivedWarehousesAreHiddenFromTheListButStillReadableById() {
      String code = code();
      long id = createOk(code, "HELMOND-001", 10, 0);
      given().delete("/warehouse/" + id).then().statusCode(204);

      given().get("/warehouse").then().body("businessUnitCode", not(hasItem(code)));
      given().get("/warehouse/" + id).then().statusCode(200).body("businessUnitCode", equalTo(code));
    }
  }

  // ------------------------------------------------------------------ create

  @Nested
  class Create {

    @Test
    void createsAWarehouseAndAnswers201() {
      String code = code();
      create(code, "ZWOLLE-002", 20, 5)
          .then()
          .statusCode(201)
          .body("id", notNullValue())
          .body("businessUnitCode", equalTo(code))
          .body("location", equalTo("ZWOLLE-002"));
      assertNotNull(activeWarehouseId(code));
    }

    @Test
    void requiresEveryField() {
      for (String missing : List.of("businessUnitCode", "location", "capacity", "stock")) {
        Map<String, Object> body = new HashMap<>(body(code(), "ZWOLLE-002", 10, 1));
        body.remove(missing);
        createRaw(body).then().statusCode(400).body("error", containsString(missing));
      }
    }

    @Test
    void rejectsBadNumbers() {
      create(code(), "ZWOLLE-002", 0, 0).then().statusCode(400).body("error", containsString("capacity"));
      create(code(), "ZWOLLE-002", 10, -1).then().statusCode(400).body("error", containsString("stock"));
      create(code(), "ZWOLLE-002", 10, 11)
          .then()
          .statusCode(400)
          .body("error", containsString("exceeds capacity"));
    }

    @Test
    void rejectsAnActiveBusinessUnitCode() {
      create("MWH.001", "ZWOLLE-002", 10, 1).then().statusCode(409);
    }

    @Test
    void neverReusesTheCodeOfAnArchivedWarehouse() {
      String code = code();
      long id = createOk(code, "ZWOLLE-002", 10, 1);
      given().delete("/warehouse/" + id).then().statusCode(204);

      create(code, "ZWOLLE-002", 10, 1)
          .then()
          .statusCode(409)
          .body("error", containsString("cannot be reused"));
    }

    @Test
    void rejectsAnUnknownLocation() {
      create(code(), "PARIS-001", 10, 1)
          .then()
          .statusCode(400)
          .body("error", containsString("not a valid location"));
    }

    @Test
    void rejectsALocationThatHasItsMaximumNumberOfWarehouses() {
      createOk(code(), "HELMOND-001", 10, 1);
      create(code(), "HELMOND-001", 10, 1)
          .then()
          .statusCode(400)
          .body("error", containsString("maximum number of warehouses"));
    }

    @Test
    void rejectsCapacityBeyondWhatIsLeftAtTheLocation() {
      createOk(code(), "AMSTERDAM-002", 50, 1);
      create(code(), "AMSTERDAM-002", 30, 1)
          .then()
          .statusCode(400)
          .body("error", containsString("25 of 75"));
      createOk(code(), "AMSTERDAM-002", 25, 1); // exactly what is left
    }

    @Test
    void archivedWarehousesFreeTheirPlaceAtTheLocation() {
      long id = createOk(code(), "HELMOND-001", 45, 1);
      given().delete("/warehouse/" + id).then().statusCode(204);
      createOk(code(), "HELMOND-001", 45, 1);
    }
  }

  // ------------------------------------------------------------------ replace

  @Nested
  class Replace {

    @Test
    void archivesTheOldWarehouseAndCreatesTheNewOneUnderTheSameCode() {
      String code = code();
      long oldId = createOk(code, "EINDHOVEN-001", 30, 10);

      replace(code, Map.of("location", "EINDHOVEN-001", "capacity", 40, "stock", 10))
          .then()
          .statusCode(200)
          .body("businessUnitCode", equalTo(code))
          .body("capacity", equalTo(40));

      Long newId = activeWarehouseId(code);
      assertNotEquals(oldId, newId);
      given().get("/warehouse/" + newId).then().body("capacity", equalTo(40));
      given().get("/warehouse/" + oldId).then().statusCode(200).body("capacity", equalTo(30));
      List<String> codes = given().get("/warehouse").jsonPath().getList("businessUnitCode");
      assertEquals(1, codes.stream().filter(code::equals).count(), "only one active per code");
    }

    @Test
    void theReplacedWarehouseDoesNotCountAgainstTheLocation() {
      // HELMOND-001 allows one warehouse; replacing it in place must still work
      String code = code();
      createOk(code, "HELMOND-001", 45, 5);
      replace(code, Map.of("location", "HELMOND-001", "capacity", 45, "stock", 5)).then().statusCode(200);
    }

    @Test
    void canMoveToAnotherLocation() {
      String code = code();
      createOk(code, "ZWOLLE-002", 20, 5);
      replace(code, Map.of("location", "AMSTERDAM-002", "capacity", 20, "stock", 5))
          .then()
          .statusCode(200)
          .body("location", equalTo("AMSTERDAM-002"));
    }

    @Test
    void stockMustMatchTheReplacedWarehouse() {
      String code = code();
      createOk(code, "ZWOLLE-002", 20, 5);
      replace(code, Map.of("location", "ZWOLLE-002", "capacity", 20, "stock", 4))
          .then()
          .statusCode(400)
          .body("error", containsString("must match"));
    }

    @Test
    void capacityMustAccommodateTheReplacedStock() {
      String code = code();
      createOk(code, "ZWOLLE-002", 20, 15);
      replace(code, Map.of("location", "ZWOLLE-002", "capacity", 10, "stock", 15))
          .then()
          .statusCode(400)
          .body("error", containsString("accommodate"));
    }

    @Test
    void appliesTheLocationRules() {
      String code = code();
      createOk(code, "ZWOLLE-002", 20, 5);
      createOk(code(), "HELMOND-001", 10, 1);

      replace(code, Map.of("location", "HELMOND-001", "capacity", 20, "stock", 5))
          .then()
          .statusCode(400)
          .body("error", containsString("maximum number"));
      replace(code, Map.of("location", "ZWOLLE-002", "capacity", 51, "stock", 5))
          .then()
          .statusCode(400)
          .body("error", containsString("exceeds"));
      replace(code, Map.of("location", "PARIS-001", "capacity", 20, "stock", 5)).then().statusCode(400);
      assertNotNull(activeWarehouseId(code), "nothing was replaced");
    }

    @Test
    void unknownOrArchivedCodeIs404() {
      replace("NO-SUCH-CODE", Map.of("location", "ZWOLLE-002", "capacity", 10, "stock", 0))
          .then()
          .statusCode(404);

      String code = code();
      long id = createOk(code, "ZWOLLE-002", 10, 0);
      given().delete("/warehouse/" + id).then().statusCode(204);
      replace(code, Map.of("location", "ZWOLLE-002", "capacity", 10, "stock", 0)).then().statusCode(404);
    }

    @Test
    void aCodeInTheBodyMustMatchThePath() {
      String code = code();
      createOk(code, "ZWOLLE-002", 10, 0);
      replace(code, Map.of("businessUnitCode", "OTHER", "location", "ZWOLLE-002", "capacity", 10, "stock", 0))
          .then()
          .statusCode(400);
      replace(code, Map.of("businessUnitCode", code, "location", "ZWOLLE-002", "capacity", 10, "stock", 0))
          .then()
          .statusCode(200);
    }
  }

  // ------------------------------------------------------------------ archive

  @Nested
  class Archive {

    @Test
    void archivesOnceThenConflicts() {
      String code = code();
      long id = createOk(code, "ZWOLLE-002", 10, 0);

      given().delete("/warehouse/" + id).then().statusCode(204);
      assertNull(activeWarehouseId(code));
      given().delete("/warehouse/" + id).then().statusCode(409).body("error", containsString("already archived"));
    }

    @Test
    void unknownIdIs404() {
      given().delete("/warehouse/999999").then().statusCode(404);
    }
  }

  // ------------------------------------------------------------------ simultaneous requests

  @Nested
  class Concurrency {

    @Test
    void sameNewCodeIsCreatedOnce() throws Exception {
      String code = code();
      List<Integer> statuses = burst(10, () -> create(code, "AMSTERDAM-002", 5, 0).statusCode());

      assertEquals(1, count(statuses, 201), statuses.toString());
      assertEquals(9, count(statuses, 409), statuses.toString());
    }

    @Test
    void locationWarehouseLimitHolds() throws Exception {
      List<Integer> statuses = burstOfCreates("ZWOLLE-002", 10, 10);
      assertEquals(2, count(statuses, 201), "ZWOLLE-002 allows 2: " + statuses);
    }

    @Test
    void locationCapacityLimitHolds() throws Exception {
      List<Integer> statuses = burstOfCreates("AMSTERDAM-002", 10, 30);
      assertEquals(2, count(statuses, 201), "2 x 30 fit in 75, a third does not: " + statuses);
    }

    @Test
    void simultaneousReplacementsLeaveExactlyOneActiveWarehouse() throws Exception {
      String code = code();
      createOk(code, "EINDHOVEN-001", 20, 5);
      List<Integer> statuses =
          burst(10, () -> replace(code, Map.of("location", "EINDHOVEN-001", "capacity", 20, "stock", 5)).statusCode());

      assertEquals(10, count(statuses, 200), "they run one after another: " + statuses);
      List<String> codes = given().get("/warehouse").jsonPath().getList("businessUnitCode");
      assertEquals(1, codes.stream().filter(code::equals).count());
    }

    @Test
    void simultaneousArchivesOfOneWarehouseSucceedOnce() throws Exception {
      long id = createOk(code(), "ZWOLLE-002", 10, 0);
      List<Integer> statuses = burst(10, () -> given().delete("/warehouse/" + id).statusCode());

      assertEquals(1, count(statuses, 204), statuses.toString());
      assertEquals(9, count(statuses, 409), statuses.toString());
    }

    private List<Integer> burstOfCreates(String location, int n, int capacity) throws Exception {
      List<Callable<Integer>> calls = new ArrayList<>();
      for (int i = 0; i < n; i++) {
        String code = code();
        calls.add(() -> create(code, location, capacity, 0).statusCode());
      }
      return burst(calls);
    }
  }

  // ------------------------------------------------------------------ helpers

  /** A fresh business unit code, archived after the test. */
  private String code() {
    String code = unique("WH");
    track(code);
    return code;
  }

  private static Map<String, Object> body(String code, String location, int capacity, int stock) {
    return Map.of("businessUnitCode", code, "location", location, "capacity", capacity, "stock", stock);
  }

  private static Response create(String code, String location, int capacity, int stock) {
    return createRaw(body(code, location, capacity, stock));
  }

  private static Response createRaw(Map<String, ?> body) {
    return given().contentType(ContentType.JSON).body(body).post("/warehouse");
  }

  private static long createOk(String code, String location, int capacity, int stock) {
    return Long.parseLong(
        create(code, location, capacity, stock).then().statusCode(201).extract().jsonPath().getString("id"));
  }

  private static Response replace(String code, Map<String, ?> body) {
    return given().contentType(ContentType.JSON).body(body).post("/warehouse/" + code + "/replacement");
  }
}
