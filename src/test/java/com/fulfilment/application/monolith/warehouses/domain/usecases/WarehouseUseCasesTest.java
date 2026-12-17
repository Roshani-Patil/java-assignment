package com.fulfilment.application.monolith.warehouses.domain.usecases;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fulfilment.application.monolith.location.LocationGateway;
import com.fulfilment.application.monolith.warehouses.domain.WarehouseException;
import com.fulfilment.application.monolith.warehouses.domain.WarehouseException.Reason;
import com.fulfilment.application.monolith.warehouses.domain.models.ArchiveDecision;
import com.fulfilment.application.monolith.warehouses.domain.models.FulfilmentLink;
import com.fulfilment.application.monolith.warehouses.domain.models.Warehouse;
import com.fulfilment.application.monolith.warehouses.domain.ports.WarehouseFulfilments;
import com.fulfilment.application.monolith.warehouses.domain.ports.WarehouseLocks;
import com.fulfilment.application.monolith.warehouses.domain.ports.WarehouseStore;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/**
 * Unit tests of the warehouse use cases: pure Java, no Quarkus and no database. The ports are
 * replaced by small in-memory fakes; locations come from the real {@link LocationGateway}.
 *
 * <p>Locations used: HELMOND-001 (max 1 warehouse, capacity 45), ZWOLLE-002 (max 2, 50),
 * AMSTERDAM-002 (max 3, 75).
 */
class WarehouseUseCasesTest {

  private InMemoryWarehouseStore store;
  private RecordingLocks locks;
  private FakeFulfilments fulfilments;
  private CreateWarehouseUseCase create;
  private ReplaceWarehouseUseCase replace;
  private ArchiveWarehouseUseCase archive;

  @BeforeEach
  void setUp() {
    store = new InMemoryWarehouseStore();
    locks = new RecordingLocks();
    fulfilments = new FakeFulfilments();
    LocationGateway locations = new LocationGateway();
    create = new CreateWarehouseUseCase(store, locations, locks);
    replace = new ReplaceWarehouseUseCase(store, locations, locks);
    archive = new ArchiveWarehouseUseCase(store, fulfilments, locks);
  }

  // ------------------------------------------------------------------ create

  @Nested
  class Create {

    @Test
    void storesAnActiveWarehouseWithACreationTime() {
      Warehouse w = warehouse("W1", "ZWOLLE-002", 20, 5);
      create.create(w);

      Warehouse stored = store.findByBusinessUnitCode("W1");
      assertNotNull(stored);
      assertNotNull(stored.id);
      assertNotNull(stored.createdAt);
      assertNull(stored.archivedAt);
    }

    @Test
    void locksTheCodeThenTheLocationBeforeReading() {
      create.create(warehouse("W1", "ZWOLLE-002", 20, 5));
      assertEquals(List.of("code:W1", "location:ZWOLLE-002"), locks.taken);
    }

    @Test
    void validatesFields() {
      assertReason(Reason.INVALID, () -> create.create(warehouse(null, "ZWOLLE-002", 10, 1)));
      assertReason(Reason.INVALID, () -> create.create(warehouse("W", " ", 10, 1)));
      assertReason(Reason.INVALID, () -> create.create(warehouse("W", "ZWOLLE-002", null, 1)));
      assertReason(Reason.INVALID, () -> create.create(warehouse("W", "ZWOLLE-002", 0, 0)));
      assertReason(Reason.INVALID, () -> create.create(warehouse("W", "ZWOLLE-002", 10, null)));
      assertReason(Reason.INVALID, () -> create.create(warehouse("W", "ZWOLLE-002", 10, -1)));
      assertReason(Reason.INVALID, () -> create.create(warehouse("W", "ZWOLLE-002", 10, 11)));
      assertTrue(store.rows.isEmpty());
    }

    @Test
    void rejectsADuplicateOrArchivedCode() {
      create.create(warehouse("W1", "ZWOLLE-002", 10, 1));
      assertReason(Reason.CONFLICT, () -> create.create(warehouse("W1", "ZWOLLE-002", 10, 1)));

      archive.archive(store.findByBusinessUnitCode("W1"));
      assertReason(Reason.CONFLICT, () -> create.create(warehouse("W1", "ZWOLLE-002", 10, 1)));
    }

    @Test
    void rejectsAnUnknownLocation() {
      assertReason(Reason.INVALID, () -> create.create(warehouse("W1", "PARIS-001", 10, 1)));
    }

    @Test
    void enforcesTheNumberOfWarehousesPerLocation() {
      create.create(warehouse("W1", "HELMOND-001", 10, 1));
      assertReason(Reason.INVALID, () -> create.create(warehouse("W2", "HELMOND-001", 10, 1)));
    }

    @Test
    void enforcesTheLocationCapacity() {
      create.create(warehouse("W1", "AMSTERDAM-002", 50, 1));
      assertReason(Reason.INVALID, () -> create.create(warehouse("W2", "AMSTERDAM-002", 26, 1)));
      create.create(warehouse("W3", "AMSTERDAM-002", 25, 1));
    }

    @Test
    void archivedWarehousesDoNotCountAgainstTheLocation() {
      create.create(warehouse("W1", "HELMOND-001", 45, 1));
      archive.archive(store.findByBusinessUnitCode("W1"));
      create.create(warehouse("W2", "HELMOND-001", 45, 1));
    }
  }

  // ------------------------------------------------------------------ replace

  @Nested
  class Replace {

    @BeforeEach
    void existing() {
      create.create(warehouse("W1", "HELMOND-001", 30, 10));
      locks.taken.clear();
    }

    @Test
    void archivesTheOldOneAndCreatesTheNewOneWithTheSameCode() {
      Warehouse old = store.findByBusinessUnitCode("W1");
      replace.replace(warehouse("W1", "HELMOND-001", 45, 10));

      Warehouse current = store.findByBusinessUnitCode("W1");
      assertEquals(45, current.capacity);
      assertFalse(Objects.equals(old.id, current.id));
      assertNotNull(store.findWarehouseById(old.id).archivedAt);
      assertEquals(List.of("code:W1", "location:HELMOND-001"), locks.taken);
    }

    @Test
    void enforcesStockMatchingAndCapacityAccommodation() {
      assertReason(Reason.INVALID, () -> replace.replace(warehouse("W1", "HELMOND-001", 30, 9)));
      assertReason(Reason.INVALID, () -> replace.replace(warehouse("W1", "HELMOND-001", 9, 10)));
      assertNull(store.findWarehouseById(store.findByBusinessUnitCode("W1").id).archivedAt);
    }

    @Test
    void enforcesTheTargetLocationRules() {
      create.create(warehouse("W2", "ZWOLLE-002", 45, 1));
      assertReason(Reason.INVALID, () -> replace.replace(warehouse("W1", "ZWOLLE-002", 10, 10)));
      assertReason(Reason.INVALID, () -> replace.replace(warehouse("W1", "PARIS-001", 30, 10)));
      assertReason(Reason.INVALID, () -> replace.replace(warehouse("W1", "HELMOND-001", 46, 10)));
    }

    @Test
    void unknownCodeIsNotFound() {
      assertReason(Reason.NOT_FOUND, () -> replace.replace(warehouse("NOPE", "HELMOND-001", 30, 10)));
    }

    @Test
    void failsIfTheOldWarehouseWasArchivedMeanwhile() {
      store.archiveOnNextFind = true; // simulates a concurrent archive between read and update
      assertReason(Reason.CONFLICT, () -> replace.replace(warehouse("W1", "HELMOND-001", 30, 10)));
    }
  }

  // ------------------------------------------------------------------ archive

  @Nested
  class Archive {

    private Warehouse w1;

    @BeforeEach
    void existing() {
      create.create(warehouse("W1", "ZWOLLE-002", 10, 1));
      create.create(warehouse("W2", "ZWOLLE-002", 10, 1));
      w1 = store.findByBusinessUnitCode("W1");
      locks.taken.clear();
    }

    @Test
    void withoutLinksItJustArchives() {
      archive.archive(w1);
      assertNull(store.findByBusinessUnitCode("W1"));
    }

    @Test
    void withLinksAndNoDecisionItAsksAndArchivesNothing() {
      fulfilments.add("W1", 1L);
      create.create(warehouse("W3", "AMSTERDAM-002", 5, 0));
      archive.archive(store.findByBusinessUnitCode("W3")); // archived: must not be a candidate

      WarehouseException e =
          assertThrows(WarehouseException.class, () -> archive.archive(w1, ArchiveDecision.none()));
      assertEquals(Reason.DECISION_REQUIRED, e.reason());
      assertEquals(1, e.affectedLinks().size());
      assertEquals(List.of("W2"), e.candidateWarehouses());
      assertNotNull(store.findByBusinessUnitCode("W1"), "nothing archived");
    }

    @Test
    void unlinkRemovesTheLinks() {
      fulfilments.add("W1", 1L);
      archive.archive(w1, ArchiveDecision.unlink());
      assertTrue(fulfilments.links("W1").isEmpty());
      assertNull(store.findByBusinessUnitCode("W1"));
    }

    @Test
    void reassignMovesTheLinksAndLocksBothCodesInSortedOrder() {
      fulfilments.add("W1", 1L);
      archive.archive(w1, ArchiveDecision.reassignTo("W2"));

      assertEquals(1, fulfilments.links("W2").size());
      assertEquals(List.of("code:W1", "code:W2"), locks.taken);
    }

    @Test
    void reassignLocksInSortedOrderEvenWhenTheTargetSortsFirst() {
      fulfilments.add("W2", 1L);
      archive.archive(store.findByBusinessUnitCode("W2"), ArchiveDecision.reassignTo("W1"));
      assertEquals(List.of("code:W1", "code:W2"), locks.taken);
    }

    @Test
    void rejectsInvalidReassignTargets() {
      fulfilments.add("W1", 1L);
      assertReason(Reason.INVALID, () -> archive.archive(w1, ArchiveDecision.reassignTo("W1")));
      assertReason(Reason.INVALID, () -> archive.archive(w1, ArchiveDecision.reassignTo("NOPE")));
      assertReason(Reason.INVALID, () -> archive.archive(w1, ArchiveDecision.reassignTo(" ")));
    }

    @Test
    void aSecondArchiveConflicts() {
      archive.archive(w1);
      assertReason(Reason.CONFLICT, () -> archive.archive(store.findWarehouseById(w1.id)));
    }

    @Test
    void aMissingWarehouseIsNotFound() {
      assertReason(Reason.NOT_FOUND, () -> archive.archive(null));
    }
  }

  // ------------------------------------------------------------------ helpers & fakes

  private static Warehouse warehouse(String code, String location, Integer capacity, Integer stock) {
    Warehouse w = new Warehouse();
    w.businessUnitCode = code;
    w.location = location;
    w.capacity = capacity;
    w.stock = stock;
    return w;
  }

  private static void assertReason(Reason expected, Executable call) {
    assertEquals(expected, assertThrows(WarehouseException.class, call).reason());
  }

  /** Copies on the way in and out, like a database would. */
  static class InMemoryWarehouseStore implements WarehouseStore {
    final Map<Long, Warehouse> rows = new HashMap<>();
    private final AtomicLong ids = new AtomicLong();
    boolean archiveOnNextFind;

    @Override
    public List<Warehouse> getAll() {
      return rows.values().stream().map(InMemoryWarehouseStore::copy).toList();
    }

    @Override
    public void create(Warehouse warehouse) {
      warehouse.id = ids.incrementAndGet();
      rows.put(warehouse.id, copy(warehouse));
    }

    @Override
    public void update(Warehouse warehouse) {
      rows.put(warehouse.id, copy(warehouse));
    }

    @Override
    public void remove(Warehouse warehouse) {
      rows.remove(warehouse.id);
    }

    @Override
    public Warehouse findByBusinessUnitCode(String code) {
      Warehouse found =
          rows.values().stream()
              .filter(w -> w.businessUnitCode.equals(code) && w.archivedAt == null)
              .findFirst()
              .map(InMemoryWarehouseStore::copy)
              .orElse(null);
      if (found != null && archiveOnNextFind) {
        archiveOnNextFind = false;
        rows.get(found.id).archivedAt = LocalDateTime.now();
      }
      return found;
    }

    @Override
    public boolean existsByBusinessUnitCode(String code) {
      return rows.values().stream().anyMatch(w -> w.businessUnitCode.equals(code));
    }

    @Override
    public Warehouse findWarehouseById(Long id) {
      Warehouse w = rows.get(id);
      return w == null ? null : copy(w);
    }

    @Override
    public List<Warehouse> findActiveByLocation(String location) {
      return rows.values().stream()
          .filter(w -> w.location.equals(location) && w.archivedAt == null)
          .map(InMemoryWarehouseStore::copy)
          .toList();
    }

    @Override
    public boolean archiveIfActive(Long id, LocalDateTime archivedAt) {
      Warehouse w = rows.get(id);
      if (w == null || w.archivedAt != null) {
        return false;
      }
      w.archivedAt = archivedAt;
      return true;
    }

    static Warehouse copy(Warehouse w) {
      Warehouse c = new Warehouse();
      c.id = w.id;
      c.businessUnitCode = w.businessUnitCode;
      c.location = w.location;
      c.capacity = w.capacity;
      c.stock = w.stock;
      c.createdAt = w.createdAt;
      c.archivedAt = w.archivedAt;
      return c;
    }
  }

  /** Records the order in which locks are taken. */
  static class RecordingLocks implements WarehouseLocks {
    final List<String> taken = new ArrayList<>();

    @Override
    public void lockBusinessUnitCode(String code) {
      taken.add("code:" + code);
    }

    @Override
    public void lockLocation(String location) {
      taken.add("location:" + location);
    }

    @Override
    public void lockProduct(Long productId) {
      taken.add("product:" + productId);
    }

    @Override
    public void lockStore(Long storeId) {
      taken.add("store:" + storeId);
    }
  }

  static class FakeFulfilments implements WarehouseFulfilments {
    private final List<FulfilmentLink> all = new ArrayList<>();
    private final AtomicLong ids = new AtomicLong();

    void add(String code, Long storeId) {
      all.add(new FulfilmentLink(ids.incrementAndGet(), storeId, "S", 1L, "P", code));
    }

    List<FulfilmentLink> links(String code) {
      return findLinks(code);
    }

    @Override
    public List<FulfilmentLink> findLinks(String code) {
      return all.stream().filter(l -> l.warehouseBusinessUnitCode().equals(code)).toList();
    }

    @Override
    public void reassign(String from, String to) {
      List<FulfilmentLink> moving = findLinks(from);
      all.removeAll(moving);
      moving.forEach(
          l -> all.add(new FulfilmentLink(l.id(), l.storeId(), l.storeName(), l.productId(), l.productName(), to)));
    }

    @Override
    public void unlinkAll(String code) {
      all.removeIf(l -> l.warehouseBusinessUnitCode().equals(code));
    }
  }
}
