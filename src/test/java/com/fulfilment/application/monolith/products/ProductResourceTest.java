package com.fulfilment.application.monolith.products;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fulfilment.application.monolith.testsupport.ApiTestBase;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@QuarkusTest
class ProductResourceTest extends ApiTestBase {

  // ------------------------------------------------------------------ read

  @Test
  void listsProductsSortedByName() {
    String b = unique("B-prod");
    String a = unique("A-prod");
    post(Map.of("name", b, "stock", 1)).then().statusCode(201);
    post(Map.of("name", a, "stock", 1)).then().statusCode(201);

    List<String> names = given().get("/product").jsonPath().getList("name");
    assertTrue(names.indexOf(a) < names.indexOf(b), "sorted by name");
  }

  @Test
  void getsAProductById() {
    given().get("/product/1").then().statusCode(200).body("name", equalTo("TONSTAD"));
  }

  @Test
  void unknownProductIs404() {
    given()
        .get("/product/999999")
        .then()
        .statusCode(404)
        .body("error", containsString("does not exist"));
  }

  // ------------------------------------------------------------------ create

  @Nested
  class Create {

    @Test
    void createsAProductWithAllFields() {
      String name = unique("P");
      post(Map.of("name", name, "description", "Oak shelf", "price", 59.99, "stock", 7))
          .then()
          .statusCode(201)
          .body("id", notNullValue())
          .body("name", equalTo(name))
          .body("description", equalTo("Oak shelf"))
          .body("price", equalTo(59.99f))
          .body("stock", equalTo(7));
    }

    @Test
    void descriptionAndPriceAreOptional() {
      post(Map.of("name", unique("P"), "stock", 0))
          .then()
          .statusCode(201)
          .body("description", nullValue())
          .body("price", nullValue());
    }

    @Test
    void rejectsAnId() {
      post(Map.of("id", 12345, "name", unique("P"), "stock", 1))
          .then()
          .statusCode(422)
          .body("error", containsString("Id was invalidly set"));
    }

    @Test
    void rejectsMissingOrBlankOrTooLongNames() {
      post(Map.of("stock", 1)).then().statusCode(422);
      post(Map.of("name", "   ", "stock", 1)).then().statusCode(422);
      post(Map.of("name", "x".repeat(41), "stock", 1))
          .then()
          .statusCode(422)
          .body("error", containsString("40"));
    }

    @Test
    void acceptsANameOfExactly40Characters() {
      String name = unique("P");
      post(Map.of("name", name + "x".repeat(40 - name.length()), "stock", 1)).then().statusCode(201);
    }

    @Test
    void rejectsNegativeStockOrPrice() {
      post(Map.of("name", unique("P"), "stock", -1))
          .then()
          .statusCode(422)
          .body("error", containsString("stock"));
      post(Map.of("name", unique("P"), "stock", 1, "price", -0.01))
          .then()
          .statusCode(422)
          .body("error", containsString("price"));
    }

    @Test
    void rejectsADuplicateName() {
      post(Map.of("name", "KALLAX", "stock", 1))
          .then()
          .statusCode(409)
          .body("error", containsString("already exists"));
    }

    @Test
    void simultaneousCreatesWithTheSameNameCreateOneProduct() throws Exception {
      String name = unique("P");
      List<Integer> statuses = burst(10, () -> post(Map.of("name", name, "stock", 1)).statusCode());

      assertEquals(1, statuses.stream().filter(s -> s == 201).count(), statuses.toString());
      assertEquals(9, statuses.stream().filter(s -> s == 409).count(), statuses.toString());
      List<String> names = given().get("/product").jsonPath().getList("name");
      assertEquals(1, names.stream().filter(name::equals).count());
    }
  }

  // ------------------------------------------------------------------ update

  @Nested
  class Update {

    @Test
    void replacesEveryField() {
      long id = createProduct();
      String name = unique("P");
      put(id, Map.of("name", name, "description", "new", "price", 10.5, "stock", 3))
          .then()
          .statusCode(200)
          .body("name", equalTo(name))
          .body("description", equalTo("new"))
          .body("price", equalTo(10.5f))
          .body("stock", equalTo(3));
      given().get("/product/" + id).then().body("stock", equalTo(3));
    }

    @Test
    void omittedOptionalFieldsAreCleared() {
      long id = post(Map.of("name", unique("P"), "description", "d", "price", 1, "stock", 1))
          .jsonPath().getLong("id");
      Map<String, Object> body = new HashMap<>();
      body.put("name", unique("P"));
      body.put("stock", 1);
      put(id, body).then().statusCode(200).body("description", nullValue()).body("price", nullValue());
    }

    @Test
    void keepingItsOwnNameIsAllowed() {
      String name = unique("P");
      long id = post(Map.of("name", name, "stock", 1)).jsonPath().getLong("id");
      put(id, Map.of("name", name, "stock", 5)).then().statusCode(200);
    }

    @Test
    void rejectsTheNameOfAnotherProduct() {
      long id = createProduct();
      put(id, Map.of("name", "KALLAX", "stock", 1)).then().statusCode(409);
    }

    @Test
    void validatesLikeCreate() {
      long id = createProduct();
      put(id, Map.of("stock", 1)).then().statusCode(422);
      put(id, Map.of("name", unique("P"), "stock", -5)).then().statusCode(422);
      put(id, Map.of("name", unique("P"), "stock", 1, "price", -1)).then().statusCode(422);
    }

    @Test
    void unknownProductIs404() {
      put(999999, Map.of("name", unique("P"), "stock", 1)).then().statusCode(404);
    }
  }

  // ------------------------------------------------------------------ delete

  @Test
  void deletesAProductWithoutLinks() {
    long id = createProduct();
    given().delete("/product/" + id).then().statusCode(204);
    given().get("/product/" + id).then().statusCode(404);
    given().delete("/product/" + id).then().statusCode(404);
    List<Integer> ids = given().get("/product").jsonPath().getList("id");
    assertTrue(!ids.contains((int) id));
  }

  @Test
  void seedProductsArePresent() {
    given().get("/product").then().body("name", hasItem("BESTÅ"));
  }

  // ------------------------------------------------------------------ helpers

  private static Response post(Map<String, ?> body) {
    return given().contentType(ContentType.JSON).body(body).post("/product");
  }

  private static Response put(long id, Map<String, ?> body) {
    return given().contentType(ContentType.JSON).body(body).put("/product/" + id);
  }
}
