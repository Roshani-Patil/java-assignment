package com.fulfilment.application.monolith.common;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.oneOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fulfilment.application.monolith.testsupport.ApiTestBase;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Checks found in the security review: inputs that used to crash the server (500), overflow the
 * capacity check, or forge log lines; and the request-id / error-body behaviour used for debugging.
 */
@QuarkusTest
class SecurityAndLoggingTest extends ApiTestBase {

  private static Response post(String path, Object body) {
    return given().contentType(ContentType.JSON).body(body).post(path);
  }

  @Nested
  class WarehouseInput {

    @Test
    void aHugeCapacityCannotOverflowTheLocationCapacityCheck() {
      // AMSTERDAM-001 allows 100 in total and already has 50. Integer.MAX_VALUE + 50 used to
      // overflow to a negative number and pass the check.
      String code = unique("OVF");
      track(code);
      post(
              "/warehouse",
              Map.of(
                  "businessUnitCode", code,
                  "location", "AMSTERDAM-001",
                  "capacity", Integer.MAX_VALUE,
                  "stock", 0))
          .then()
          .statusCode(oneOf(400, 409));
      assertNull(activeWarehouseId(code), "no warehouse was created");
    }

    @Test
    void aTooLongBusinessUnitCodeIs400NotA500() {
      post(
              "/warehouse",
              Map.of(
                  "businessUnitCode", "A".repeat(300),
                  "location", "VETSBY-001",
                  "capacity", 1,
                  "stock", 0))
          .then()
          .statusCode(400)
          .body("error", containsString("businessUnitCode"));
    }

    @Test
    void aBusinessUnitCodeWithSpacesOrSlashesIsRejected() {
      for (String code : new String[] {"MWH 1", "MWH/1", "MWH\n1", "<b>"}) {
        post(
                "/warehouse",
                Map.of("businessUnitCode", code, "location", "VETSBY-001", "capacity", 1, "stock", 0))
            .then()
            .statusCode(400);
      }
    }
  }

  @Nested
  class ProductInput {

    @Test
    void aTooLongDescriptionIs422NotA500() {
      post("/product", Map.of("name", unique("D"), "description", "d".repeat(256), "stock", 1))
          .then()
          .statusCode(422)
          .body("error", containsString("description"));
    }

    @Test
    void aPriceTooLargeForTheColumnIs422NotA500() {
      post("/product", Map.of("name", unique("P"), "price", 123456789012L, "stock", 1))
          .then()
          .statusCode(422);
    }

    @Test
    void aPriceWithMoreThanTwoDecimalsIsRejectedInsteadOfRounded() {
      post("/product", Map.of("name", unique("P"), "price", 1.234, "stock", 1))
          .then()
          .statusCode(422)
          .body("error", containsString("2 decimals"));
    }

    @Test
    void theLargestPriceThatFitsIsAccepted() {
      post("/product", Map.of("name", unique("P"), "price", 99999999.99, "stock", 1))
          .then()
          .statusCode(201);
    }
  }

  @Nested
  class LogForging {

    @Test
    void namesWithLineBreaksAreRejected() {
      String forged = "evil\n2026-01-01 ERROR fake log line";
      post("/store", Map.of("name", forged, "quantityProductsInStock", 1)).then().statusCode(422);
      post("/product", Map.of("name", forged, "stock", 1)).then().statusCode(422);
    }

    @Test
    void forLogNeutralisesControlCharactersAndLimitsLength() {
      assertEquals("a?b?c", InputRules.forLog("a\nb\rc"));
      assertEquals(203, InputRules.forLog("x".repeat(500)).length());
      assertEquals("null", InputRules.forLog(null));
    }
  }

  @Nested
  class RequestIds {

    @Test
    void everyResponseCarriesAGeneratedRequestId() {
      given()
          .get("/product/1")
          .then()
          .statusCode(200)
          .header(RequestLoggingFilter.HEADER, matchesPattern("[0-9a-f-]{36}"));
    }

    @Test
    void aWellFormedCallerIdIsKept() {
      given()
          .header(RequestLoggingFilter.HEADER, "checkout-1234")
          .get("/product/1")
          .then()
          .header(RequestLoggingFilter.HEADER, equalTo("checkout-1234"));
    }

    @Test
    void aMalformedCallerIdIsReplaced() {
      given()
          .header(RequestLoggingFilter.HEADER, "bad id; drop table")
          .get("/product/1")
          .then()
          .header(RequestLoggingFilter.HEADER, matchesPattern("[0-9a-f-]{36}"));
    }
  }

  @Nested
  class Errors {

    @Test
    void internalErrorsHideDetailsAndReturnTheRequestId() {
      Response response =
          given().header(RequestLoggingFilter.HEADER, "trace-500-test").get("/test-only/failure");
      response
          .then()
          .statusCode(500)
          .body("requestId", equalTo("trace-500-test"))
          .body("error", containsString("Internal server error"))
          .body(not(containsString("jdbc")))
          .body(not(containsString("IllegalStateException")));
    }

    @Test
    void clientErrorsStillExplainWhatIsWrong() {
      given()
          .get("/product/999999")
          .then()
          .statusCode(404)
          .body("error", containsString("does not exist"));
    }
  }

  @Test
  void securityHeadersAreSet() {
    given()
        .get("/product/1")
        .then()
        .header("X-Content-Type-Options", "nosniff")
        .header("X-Frame-Options", "DENY");
  }

  @Test
  void healthEndpointsAnswer() {
    given().get("/q/health/ready").then().statusCode(200).body("status", equalTo("UP"));
    given().get("/q/health/live").then().statusCode(200);
  }
}
