package com.fulfilment.application.monolith.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.inject.Inject;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import java.sql.SQLException;
import org.jboss.logging.Logger;
import org.jboss.logging.MDC;

/**
 * Turns every exception thrown while handling a request into a JSON error response. It is the
 * single mapper for all resources.
 *
 * <ul>
 *   <li><b>Client errors (4xx)</b> answer {@code {exceptionType, code, error}}; the message is
 *       written by our own code and is safe to show. Logged at INFO without a stack trace.
 *   <li>A {@link WebApplicationException} that already carries a body (such as the "decision
 *       required" answers of the archive and delete operations) is returned unchanged.
 *   <li>A PostgreSQL <b>unique violation</b> becomes 409: two simultaneous requests can both pass
 *       an "is it free?" check and the database then rejects the second at commit.
 *   <li><b>Server errors (5xx)</b> answer only {@code {code, error, requestId}}. Internal details
 *       (exception class, SQL messages) are never sent to the caller, because they can reveal how
 *       the system is built; they are logged with the full stack trace under the same request id,
 *       so the caller can quote the id and the log entry can be found.
 * </ul>
 */
@Provider
public class ErrorMapper implements ExceptionMapper<Exception> {

  private static final Logger LOGGER = Logger.getLogger(ErrorMapper.class);

  @Inject ObjectMapper objectMapper;

  @Override
  public Response toResponse(Exception exception) {
    int code = 500;
    String message = exception.getMessage();
    if (exception instanceof WebApplicationException webException) {
      Response response = webException.getResponse();
      code = response.getStatus();
      if (response.hasEntity()) {
        LOGGER.infof("Request answered %d with a structured body: %s", code, InputRules.forLog(message));
        return response;
      }
    } else if (isUniqueViolation(exception)) {
      code = 409;
      message = "A record with the same unique value already exists (it was created concurrently).";
    }

    ObjectNode body = objectMapper.createObjectNode();
    if (code >= 500) {
      Object requestId = MDC.get(RequestLoggingFilter.MDC_KEY);
      LOGGER.error("Unexpected error while handling the request", exception);
      body.put("code", code);
      body.put("error", "Internal server error. Quote the requestId when reporting it.");
      if (requestId != null) {
        body.put("requestId", requestId.toString());
      }
    } else {
      LOGGER.infof("Request rejected with %d: %s", code, InputRules.forLog(message));
      body.put("exceptionType", exception.getClass().getName());
      body.put("code", code);
      if (message != null) {
        body.put("error", message);
      }
    }
    return Response.status(code).type(MediaType.APPLICATION_JSON).entity(body).build();
  }

  /** PostgreSQL unique_violation (SQLSTATE 23505) anywhere in the cause chain. */
  private static boolean isUniqueViolation(Throwable exception) {
    for (Throwable t = exception; t != null && t.getCause() != t; t = t.getCause()) {
      if (t instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
        return true;
      }
      if (t instanceof org.hibernate.exception.ConstraintViolationException hibernate
          && hibernate.getSQLException() != null
          && "23505".equals(hibernate.getSQLException().getSQLState())) {
        return true;
      }
    }
    return false;
  }
}
