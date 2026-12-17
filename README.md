# Java Code Assignment – Fulfilment monolith

A Quarkus application that manages **stores**, **products** and **warehouses**, and the
**fulfilment links** between them ("warehouse X supplies product Y to store Z").

- The tasks are in [CODE_ASSIGNMENT](CODE_ASSIGNMENT.md); background in [BRIEFING](BRIEFING.md) and
  [QUESTIONS](QUESTIONS.md).
- Built on Quarkus 3.13, Hibernate ORM with Panache, PostgreSQL and Quarkus REST. The warehouse API
  is generated from `src/main/resources/openapi/warehouse-openapi.yaml`.

---

## 1. Requirements

| Tool | Version | Why |
|------|---------|-----|
| JDK | **17 or 21** | Much newer JDKs are not supported by Quarkus 3.13 and fail the build. |
| Docker (or Podman) | any recent | Dev mode and the tests start a PostgreSQL container automatically (Quarkus Dev Services). |
| Maven | not needed | Use the wrapper: `./mvnw` (Linux/macOS/Git Bash) or `mvnw.cmd` (Windows cmd/PowerShell). |

Point `JAVA_HOME` at the JDK before running anything:

```sh
# Linux / macOS / Git Bash
export JAVA_HOME=/path/to/jdk-21
export PATH="$JAVA_HOME/bin:$PATH"
java -version          # must say 17 or 21
```

```powershell
# Windows PowerShell
$env:JAVA_HOME = "C:\path\to\jdk-21"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
java -version
```

---

## 2. Run locally (dev mode)

Start Docker, then:

```sh
./mvnw quarkus:dev
```

- The app runs on <http://localhost:8080>. Use `-Dquarkus.http.port=8081` if 8080 is taken.
- A throw-away PostgreSQL container is started. The schema is **recreated on every start** and
  filled with the sample data in `src/main/resources/import.sql`: 3 stores, 3 products, 3 warehouses
  (`MWH.001`, `MWH.012`, `MWH.023`) and 6 fulfilment links.
- Code changes are applied on the next request (live reload).
- The log shows every SQL statement and DEBUG messages from the application. Press `h` in the
  terminal for the dev-mode commands.

### Where to look

| URL | What |
|-----|------|
| <http://localhost:8080/q/swagger-ui> | Swagger UI: try every endpoint from the browser |
| <http://localhost:8080/q/openapi> | OpenAPI document |
| <http://localhost:8080/q/dev-ui> | Dev UI (dev mode only): config, Dev Services, database connection |
| <http://localhost:8080/q/health> | Health checks (`/q/health/live`, `/q/health/ready`) |

**Database tables:** the Dev UI's *Dev Services* card shows the JDBC URL. The username, password and
database name are all `quarkus`. Connect with any SQL client, or run
`docker exec -it <postgres container> psql -U quarkus quarkus`. Tables: `store`, `product`,
`warehouse`, `fulfilment`.

### Quick tour with curl

```sh
curl localhost:8080/store
curl localhost:8080/product
curl localhost:8080/warehouse
curl "localhost:8080/fulfilment?warehouseBusinessUnitCode=MWH.012"

# create a warehouse (201)
curl -X POST localhost:8080/warehouse -H 'Content-Type: application/json' \
     -d '{"businessUnitCode":"MWH.100","location":"VETSBY-001","capacity":20,"stock":0}'

# archiving a warehouse that still has links asks first (409 lists the links and the choices)
curl -i -X DELETE localhost:8080/warehouse/2
curl -i -X DELETE "localhost:8080/warehouse/2?reassignTo=MWH.001"   # move the links, then archive
curl -i -X DELETE "localhost:8080/warehouse/2?unlink=true"          # or remove the links
```

---

## 3. API overview

| Resource | Endpoints |
|----------|-----------|
| `/store` | `GET`, `GET /{id}`, `POST`, `PUT /{id}`, `PATCH /{id}`, `DELETE /{id}` |
| `/product` | `GET`, `GET /{id}`, `POST`, `PUT /{id}`, `DELETE /{id}` |
| `/warehouse` | `GET` (active only), `GET /{id}`, `POST`, `POST /{businessUnitCode}/replacement`, `DELETE /{id}` (archive) |
| `/fulfilment` | `GET` (filters `storeId`, `productId`, `warehouseBusinessUnitCode`), `GET /{id}`, `POST`, `POST /move-store`, `DELETE /{id}` |

Rules the API enforces:

- **Status codes:** 400 and 422 mean invalid input, 404 means unknown id, 409 means a conflict
  (duplicate name, a business rule, a decision required, or a simultaneous change that lost).
- **Warehouses:** a business unit code is never reused after archiving. It is only carried over by a
  *replacement*. Location limits (number of warehouses, total capacity) apply, and capacity must be
  at least the stock.
- **Fulfilment links** point to a warehouse's business unit code, so they follow a replacement
  automatically. A product is fulfilled by at most 2 warehouses per store, a store is served by at
  most 3 warehouses, and a warehouse stocks at most 5 product types.
- **Destructive operations ask first.** Archiving a warehouse, or deleting a store or product, that
  still has links answers `409` with `decisionRequired`, the affected links, the candidates and the
  options. Repeat the call with `?reassignTo=<target>` or `?unlink=true`.
- **Simultaneous requests** are serialised with PostgreSQL advisory locks per business unit code,
  location, store and product, so two requests cannot both pass a check that only one of them may.
- **Store changes** are sent to the legacy store system only **after** the database commit.

---

## 4. Tests

```sh
./mvnw test
```

Docker must be running: the tests use their own PostgreSQL container. The suite (150 tests) covers
every endpoint, the business rules, the "decision required" flows, the after-commit legacy sync,
concurrent requests, and the security checks (`common/SecurityAndLoggingTest`). The pure use case
tests (`WarehouseUseCasesTest`) do not need Quarkus or Docker.

Run one class with `./mvnw test -Dtest=WarehouseResourceTest`.

---

## 5. Build and deploy

### 5.1 Build

```sh
./mvnw package                 # runs the tests; add -DskipTests to skip them
```

The result is `target/quarkus-app/`. Deploy the **whole directory**, not only the jar.

### 5.2 Database

Production uses your own PostgreSQL (12 or newer). For a local trial:

```sh
docker run -d --name fulfilment-db -e POSTGRES_USER=quarkus_test -e POSTGRES_PASSWORD=change-me \
       -e POSTGRES_DB=quarkus_test -p 15432:5432 postgres:14
```

### 5.3 Configuration (environment variables)

| Variable | Default | Meaning |
|----------|---------|---------|
| `DB_URL` | `jdbc:postgresql://localhost:15432/quarkus_test` | JDBC URL |
| `DB_USERNAME` | `quarkus_test` | Database user |
| `DB_PASSWORD` | **none: required** | Database password. There is no default on purpose; without it the database rejects the login and the start fails. |
| `DB_POOL_MIN` / `DB_POOL_MAX` | `2` / `8` | Connection pool size |
| `DB_SCHEMA_GENERATION` | `update` | `update` creates missing tables and keeps data; use `none` once the schema is managed by a migration tool. Never use `drop-and-create` in production. |
| `APP_LOG_LEVEL` | `INFO` | Log level of the application's own classes (`DEBUG` shows every lock) |
| `OPENAPI_ENABLED` | `false` | Serve `/q/openapi` in production |
| `QUARKUS_HTTP_PORT` | `8080` | HTTP port |

Any other Quarkus property can be set the same way (upper case, `.` and `-` become `_`).

In production **no sample data is loaded** and the schema is **never dropped**. At start-up the app
creates (if missing) the partial unique index that allows only one active warehouse per business
unit code.

### 5.4 Run as a JVM application

```sh
export DB_URL=jdbc:postgresql://localhost:15432/quarkus_test
export DB_USERNAME=quarkus_test
export DB_PASSWORD=change-me
java -jar target/quarkus-app/quarkus-run.jar
```

### 5.5 Run as a container

```sh
./mvnw package -DskipTests
docker build -f src/main/docker/Dockerfile.jvm -t fulfilment-monolith:latest .

docker run --rm -p 8080:8080 \
  -e DB_URL=jdbc:postgresql://host.docker.internal:15432/quarkus_test \
  -e DB_USERNAME=quarkus_test -e DB_PASSWORD=change-me \
  fulfilment-monolith:latest
```

- From inside a container, `localhost` is the container itself. Use `host.docker.internal`
  (Docker Desktop) for a database on your machine, or put both containers on one Docker network
  and use the database container's name as host.
- The image runs as a non-root user (uid 185).
- For Kubernetes, use `/q/health/live` as the liveness probe and `/q/health/ready` as the readiness
  probe. Readiness includes the database connection.
- Secrets such as `DB_PASSWORD` belong in your platform's secret store, not in the image.

---

## 6. Logs and debugging

Each log line looks like this:

```
2026-12-17 15:26:47,645 INFO  [com.ful.app.mon.sto.StoreResource] (executor-thread-1) [req:01114ad1-...] Store created: id=4 name=KALLAX quantity=1
```

- **Request id:** every request gets an id, written on every log line of that request (`[req:...]`)
  and returned in the `X-Request-Id` response header. A caller can send its own `X-Request-Id`
  (8–64 characters `A-Z a-z 0-9 . _ -`) to correlate across systems. Search the log for the id to
  see everything one request did.
- **One summary line per request:** `POST /warehouse -> 201 (12 ms)`. 5xx responses are logged at
  ERROR.
- **Business events** are logged at INFO: created, updated or deleted stores and products;
  warehouses created, replaced or archived (with what happened to their links); links created,
  moved or removed; legacy sync results; and archive or delete calls that need a decision.
- **Rejected requests** (4xx) log the reason at INFO, without a stack trace.
- **Unexpected errors** (5xx) log the full stack trace. The caller only gets
  `{"code":500,"error":"Internal server error...","requestId":"..."}`, so internal details are not
  exposed. Quote the `requestId` to find the stack trace.
- **Lock waits** over 200 ms are logged at INFO (`Waited 350 ms for the business unit code lock on
  MWH.001`). With `APP_LOG_LEVEL=DEBUG` every lock is logged.
- User-supplied text is cleaned before it is logged (line breaks are replaced), so a request cannot
  forge log lines.

Useful switches:

```sh
APP_LOG_LEVEL=DEBUG java -jar target/quarkus-app/quarkus-run.jar                 # more detail from the app
QUARKUS_HIBERNATE_ORM_LOG_SQL=true java -jar target/quarkus-app/quarkus-run.jar  # print SQL
./mvnw quarkus:dev -Ddebug=5005                                                   # attach a debugger on 5005
```

---

## 7. Security notes

Already in place: input validation with clear 4xx answers instead of 500s, size limits that match
the database columns, overflow-safe capacity checks, parameterised queries only, no internal
details in error bodies, protection against log forging, the `X-Content-Type-Options`,
`X-Frame-Options` and `Referrer-Policy` headers, credentials from the environment, no schema drop
in production, Swagger UI and the OpenAPI document off in production, and a non-root container.

**Not included, and needed before real use:**

- **Authentication and authorisation.** Every endpoint, including the deletes, is open. Add
  `quarkus-oidc` (or `smallrye-jwt`) and `@RolesAllowed`, for example read for everyone and change
  only for an operations role.
- **TLS:** terminate HTTPS at the ingress or load balancer, or configure `quarkus.http.ssl`.
- **Rate limiting:** at the API gateway or ingress.
- **Dependency updates:** Quarkus 3.13 is no longer current. Upgrade to a maintained release and
  scan dependencies regularly (for example OWASP Dependency-Check or GitHub Dependabot).

---

## 8. Troubleshooting

| Problem | Fix |
|---------|-----|
| `./mvnw` fails because `.mvn/wrapper` is missing | Restore the `.mvn/wrapper` folder from the original archive, or run `mvn wrapper:wrapper` with a local Maven. |
| Build fails with an unsupported class file or Java version | Use JDK 17 or 21 (see section 1). |
| `Could not find a valid Docker environment` | Start Docker Desktop or Podman. Dev mode and the tests need it. |
| `Port 8080 already in use` | Stop the other process or use `-Dquarkus.http.port=8081`. |
| Prod start fails with `SCRAM-based authentication, but no password was provided` | Set `DB_PASSWORD` and the other `DB_*` variables (section 5.3). |
| IntelliJ does not see `com.warehouse.api.*` | Run `./mvnw compile` once, then mark `target/generated-sources/jaxrs` as a generated sources root. |
