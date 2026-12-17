package com.fulfilment.application.monolith.fulfilment;

import com.fulfilment.application.monolith.fulfilment.FulfilmentDtos.FulfilmentResponse;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 409 answer that "asks" the caller what to do with fulfilment links before deleting the store or
 * product they belong to. Same shape as the warehouse archive question: the affected links, the
 * candidates they could move to, and the two ways to repeat the request.
 */
public class DecisionRequiredException extends WebApplicationException {

  public DecisionRequiredException(
      String message,
      List<FulfilmentResponse> affected,
      List<Map<String, Object>> candidates,
      String requestPath,
      String candidateKind) {
    super(message, build(message, affected, candidates, requestPath, candidateKind));
  }

  private static Response build(
      String message,
      List<FulfilmentResponse> affected,
      List<Map<String, Object>> candidates,
      String requestPath,
      String candidateKind) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", 409);
    body.put("decisionRequired", true);
    body.put("error", message);
    body.put("affectedFulfilments", affected);
    body.put("candidate" + candidateKind, candidates);
    body.put(
        "options",
        List.of(
            Map.of(
                "description", "Move the links to another " + candidateKind.toLowerCase().replaceAll("s$", ""),
                "request", "DELETE " + requestPath + "?reassignTo=<id>"),
            Map.of(
                "description", "Remove the links",
                "request", "DELETE " + requestPath + "?unlink=true")));
    return Response.status(409).type(MediaType.APPLICATION_JSON).entity(body).build();
  }
}
