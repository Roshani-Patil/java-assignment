# Questions

Here we have 3 questions related to the code base for you to answer. It is not about right or wrong, but more about what's the reasoning behind your decisions.

1. In this code base, we have some different implementation strategies when it comes to database access layer and manipulation. If you would maintain this code base, would you refactor any of those? Why?

**Answer:**
```txt
There are three styles today:

- Store: Active Record. Store extends PanacheEntity, and the resource calls store.persist(),
  Store.findById(...) and entity.delete() directly.
- Product: Repository. Product is a plain @Entity and ProductRepository (PanacheRepository)
  does the persistence.
- Warehouse: Ports & Adapters. The use cases work on a domain model (Warehouse) and talk to
  the database through a port (WarehouseStore). DbWarehouse + WarehouseRepository are the
  JPA adapter and map between the two. (Fulfilment, which I added, uses a repository plus a
  service.)

Yes, I would refactor, but towards "consistent by default, layered by complexity", not
towards one style everywhere:

1. Store -> repository pattern, like Product. Active Record puts persistence on the entity
   through static methods. Those are harder to replace in tests, and the resource ends up
   holding persistence and business logic together. Two ways of doing simple CRUD in one
   code base is a cost for every new developer, so I would pick the repository style.

2. Move the business logic out of the Store and Product resources into a small service.
   Today the resources do validation, uniqueness checks and transaction handling. The
   resource should only map HTTP to calls; the service owns the transaction and the rules.
   Warehouse already works this way.

3. Keep Ports & Adapters for Warehouse. That is where the real rules are (location limits,
   capacity, replace/archive, never reusing a code, concurrency). The separation paid off:
   the use cases are tested without a database (WarehouseUseCasesTest) and the locking is
   hidden behind a port. Doing the same for plain CRUD like Store or Product would be
   mapping code with no benefit, so the amount of layering should follow the amount of
   domain logic.

4. Manage the schema with migrations (Flyway) instead of Hibernate generation. Things like
   the partial unique index on active business unit codes cannot be expressed with JPA
   annotations (today a start-up bean creates it), and production needs versioned,
   reviewable schema changes.

I would do this step by step. The API tests already pin down the external behaviour, so
each refactoring can be checked against them.
```
----
2. When it comes to API spec and endpoints handlers, we have an Open API yaml file for the `Warehouse` API from which we generate code, but for the other endpoints - `Product` and `Store` - we just coded directly everything. What would be your thoughts about what are the pros and cons of each approach and what would be your choice?

**Answer:**
```txt
Contract-first (Warehouse: OpenAPI yaml -> generated interface and beans)

Pros
- The contract is the single source of truth and can be agreed with consumers before any
  code exists; teams can work in parallel and generate clients from it.
- Documentation cannot drift from the implementation: the code does not compile if it does
  not implement the contract.
- API changes are visible in review as a yaml diff, so breaking changes are easier to spot.

Cons (several of which I hit in this assignment)
- You are bound to what the generator produces: @ResponseStatus(201) on the implementing
  method was ignored, so I needed a response filter for the 201. Ids became strings, and
  the generated beans need mapping to the domain model.
- Every change goes through the yaml (adding reassignTo/unlink to archive meant editing the
  spec and regenerating), and there is an extra build step and IDE setup for generated
  sources.
- Rich or non-standard responses, like the 409 "decision required" body, are harder to
  model precisely.

Code-first (Product, Store: hand-written JAX-RS resources)

Pros
- Fast and flexible; everything is plain Java and refactoring tools work on it.
- A spec can still be generated from the code (smallrye-openapi serves /q/openapi and
  Swagger UI for these endpoints too).

Cons
- The contract is a side effect of the code: an innocent refactoring (renaming a field,
  changing a status code) silently breaks consumers, and nothing forces a review of it.
- The quality of the documentation depends on discipline with annotations.

My choice
- Contract-first for APIs that other teams or systems consume, which in a fulfilment
  platform is most of them. The cost of a broken consumer is much higher than the
  generator's friction, and I would add a CI check that compares the spec with the last
  release (e.g. openapi-diff) so breaking changes are deliberate.
- Code-first is acceptable for internal or short-lived endpoints, as long as a test
  snapshots the generated spec so that changes still show up in review.
- In this code base I would move Store and Product to contract-first as well, mainly for
  consistency: one way of defining APIs, one review process.
```
----
3. Given the need to balance thorough testing with time and resource constraints, how would you prioritize and implement tests for this project? Which types of tests would you focus on, and how would you ensure test coverage remains effective over time?

**Answer:**
```txt
I prioritise by risk: where would a bug cost the most, and what is the cheapest test that
catches it?

1. Business rules as fast unit tests (highest priority). Warehouse creation, replacement
   and archiving, location and capacity limits, never reusing a code, and the fulfilment
   limits (2 / 3 / 5) are where mistakes cost money. Because the warehouse use cases sit
   behind ports, they are tested with in-memory fakes (WarehouseUseCasesTest): many edge
   cases, milliseconds each, no Docker.

2. API integration tests against a real PostgreSQL (@QuarkusTest + RestAssured, database
   from Dev Services). One group per endpoint: happy path, validation (400/422), not found
   (404), conflicts (409). These catch what unit tests cannot: wiring, transactions, SQL,
   constraints, JSON mapping. They found real bugs here: concurrent duplicate names gave a
   500 instead of a 409, archiving changed data before asking for a decision, and an
   inverted check in product update.

3. Targeted tests for the risky technical parts:
   - Concurrency: fire simultaneous requests and assert that exactly one wins (same code,
     last free slot at a location). I checked that these tests fail when the locks are
     removed; a concurrency test that cannot fail is worthless.
   - Transaction boundaries: the legacy store system must only be called after commit.
     The test replaces the gateway and checks that the data was already committed when it
     was called.

4. Little or nothing for getters, generated code or framework behaviour.

Keeping the tests effective over time:
- Run the whole suite in CI on every pull request, and do not merge on red.
- Every bug fix starts with a test that reproduces the bug.
- Use coverage (JaCoCo) as a signal, not a target: look for untested domain and use case
  code, not for a percentage. Run mutation testing (PIT) on the domain package now and
  then, to check that tests actually assert something.
- Keep tests independent and fast: unique test data, cleanup after each test, no order
  dependencies. Fix or delete flaky tests immediately, because a flaky suite gets ignored.
- Keep the pyramid: most cases in unit tests, fewer API tests, very few end-to-end tests.
- If other teams consume the APIs, add contract tests (or the spec-diff check from
  question 2) so the API does not break silently.
```