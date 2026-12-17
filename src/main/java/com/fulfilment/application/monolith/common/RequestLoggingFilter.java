package com.fulfilment.application.monolith.common;

import jakarta.annotation.Priority;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.ext.Provider;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jboss.logging.Logger;
import org.jboss.logging.MDC;

/**
 * Gives every API request an id and writes one summary line per request.
 *
 * <ul>
 *   <li>The id is taken from the {@code X-Request-Id} header when the caller sends a well-formed
 *       one (so a request can be followed across systems), otherwise a new one is generated. It is
 *       returned in the {@code X-Request-Id} response header and in 5xx error bodies.
 *   <li>The id is put in the logging context as {@code requestId}; the log format prints it on
 *       every line written while handling the request ({@code [req:...]}), so all lines of one
 *       request can be found with a single search.
 *   <li>Summary line: {@code POST /warehouse -> 201 (12 ms)}. Server errors are logged as ERROR,
 *       client errors as INFO, the rest as INFO; Quarkus' own {@code /q/...} endpoints at DEBUG.
 * </ul>
 */
@Provider
@Priority(Priorities.USER - 100) // before the other filters, so they log with the id too
public class RequestLoggingFilter implements ContainerRequestFilter, ContainerResponseFilter {

  public static final String HEADER = "X-Request-Id";
  public static final String MDC_KEY = "requestId";

  private static final Logger LOGGER = Logger.getLogger(RequestLoggingFilter.class);
  private static final String START = RequestLoggingFilter.class.getName() + ".start";
  /** Only accept caller ids that cannot inject anything into headers or logs. */
  private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9._-]{8,64}");

  @Override
  public void filter(ContainerRequestContext request) {
    String incoming = request.getHeaderString(HEADER);
    String id =
        incoming != null && VALID_ID.matcher(incoming).matches()
            ? incoming
            : UUID.randomUUID().toString();
    MDC.put(MDC_KEY, id);
    request.setProperty(MDC_KEY, id);
    request.setProperty(START, System.nanoTime());
  }

  @Override
  public void filter(ContainerRequestContext request, ContainerResponseContext response) {
    Object id = request.getProperty(MDC_KEY);
    if (id != null) {
      response.getHeaders().putSingle(HEADER, id);
      MDC.put(MDC_KEY, id); // the response may be written on another thread
    }
    Object start = request.getProperty(START);
    long millis = start == null ? -1 : (System.nanoTime() - (long) start) / 1_000_000;
    // raw (still URL-encoded) path: a %0A in the URL cannot break the log line
    String path = request.getUriInfo().getRequestUri().getRawPath();
    int status = response.getStatus();
    String line = String.format("%s %s -> %d (%d ms)", request.getMethod(), path, status, millis);

    if (path.startsWith("/q/")) {
      LOGGER.debug(line);
    } else if (status >= 500) {
      LOGGER.error(line);
    } else {
      LOGGER.info(line);
    }
    MDC.remove(MDC_KEY);
  }
}
