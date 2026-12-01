package de.lightrixx.easyspawners.storage;

import static org.junit.jupiter.api.Assertions.*;

import de.lightrixx.easyspawners.Fixtures;
import de.lightrixx.easyspawners.economy.EconomyGateway;
import de.lightrixx.easyspawners.model.Sale;
import de.lightrixx.easyspawners.model.SpawnerDirectory;
import de.lightrixx.easyspawners.model.SpawnerState;
import de.lightrixx.easyspawners.model.Transfer;
import de.lightrixx.easyspawners.service.SalePlanner;
import de.lightrixx.easyspawners.service.SaleProcessor;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Reale SQL-Transaktionen in H2/MySQL-Modus; kein Ersatz für einen MySQL-Livetest. */
class MysqlStoreTest {
    JdbcDataSource data;
    MysqlStore store;
    IoQueue io;
    UUID instance;

    @BeforeEach
    void setup() throws Exception {
        data = new JdbcDataSource();
        data.setURL(
                "jdbc:h2:mem:"
                        + UUID.randomUUID()
                        + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        instance = UUID.randomUUID();
        store = new MysqlStore(data, instance);
        store.initialize();
        io = new IoQueue(64);
    }

    @AfterEach
    void cleanup() throws Exception {
        io.drain(Duration.ofSeconds(5));
        store.close();
    }

    SpawnerState insert(long loot) throws Exception {
        var state = Fixtures.state(1, loot);
        store.save(List.of(new MysqlStore.Change(null, state)));
        return state;
    }

    @Test
    void insertLoadUpdateAndChunkIndexPreserveAllData() throws Exception {
        var before = insert(60);
        assertEquals(before, store.load(before.id()));
        assertEquals(List.of(before), store.loadChunk(before.position().world(), -2, 1));
        var after = before.withStock(Map.of("ROTTEN_FLESH", 100L));
        store.save(List.of(new MysqlStore.Change(before, after)));
        assertEquals(after, store.load(before.id()));
        assertEquals(List.of(), store.loadChunk(before.position().world(), 0, 0));
    }

    @Test
    void ownerDirectoryIsPagedAndTransferKeepsStockButClearsTrust() throws Exception {
        var first = insert(60); insert(4); insert(9);
        assertEquals(2, store.owned(Fixtures.OWNER, 1, 2).entries().size());
        assertTrue(store.owned(Fixtures.OWNER, 1, 2).more());
        assertEquals(1, store.owned(Fixtures.OWNER, 2, 2).entries().size());
        assertFalse(store.owned(Fixtures.OWNER, 2, 2).more());
        assertTrue(store.owned(UUID.randomUUID(), 1, 12).entries().isEmpty());
        var next = first.transferTo(Fixtures.MANAGER, "Manager");
        assertEquals(first.stock(), next.stock()); assertEquals(first.credit(), next.credit());
        assertTrue(next.trusted().isEmpty()); assertFalse(first.sameOwnership(next));
        assertTrue(first.sameOwnership(first.withStock(Map.of("ROTTEN_FLESH", 70L))));
        store.save(List.of(new MysqlStore.Change(first, next)));
        assertEquals(List.of(next), store.owned(Fixtures.MANAGER, 1, 12).entries());
        assertEquals(2, store.owned(Fixtures.OWNER, 1, 12).entries().size());
        var other = new MysqlStore(data, UUID.randomUUID());
        try { other.initialize(); assertTrue(other.owned(Fixtures.MANAGER, 1, 12).entries().isEmpty()); }
        finally { other.close(); }
        assertThrows(IllegalArgumentException.class, () -> store.owned(Fixtures.OWNER, 0, 12));
        assertThrows(IllegalArgumentException.class, () -> first.transferTo(Fixtures.OWNER, "Owner"));
    }

    @Test
    void directoryScopesSearchAndPagesDoNotExposeForeignInventories() throws Exception {
        var named = Fixtures.state(2, 11).configure("Höhle_100", true);
        var otherName = Fixtures.state(1, 7).configure("HöhleX100", false);
        store.save(
                List.of(
                        new MysqlStore.Change(null, named),
                        new MysqlStore.Change(null, otherName)));
        var owner = new SpawnerDirectory(Fixtures.OWNER, SpawnerDirectory.Scope.OWNED, "HÖHLE_", 1);
        assertEquals(List.of(named), store.directory(owner).entries());
        assertEquals(
                List.of(named),
                store.directory(
                                new SpawnerDirectory(
                                        Fixtures.MANAGER,
                                        SpawnerDirectory.Scope.TRUSTED,
                                        "höhle_",
                                        1))
                        .entries());
        assertTrue(
                store.directory(
                                new SpawnerDirectory(
                                        Fixtures.OWNER, SpawnerDirectory.Scope.TRUSTED, "", 1))
                        .entries()
                        .isEmpty());
        assertTrue(
                store.directory(
                                new SpawnerDirectory(
                                        UUID.randomUUID(), SpawnerDirectory.Scope.TRUSTED, "", 1))
                        .entries()
                        .isEmpty());
        assertTrue(
                store.directory(
                                new SpawnerDirectory(
                                        Fixtures.OWNER, SpawnerDirectory.Scope.OWNED, "%", 1))
                        .entries()
                        .isEmpty());
        var foreign = new MysqlStore(data, UUID.randomUUID());
        try {
            foreign.initialize();
            assertTrue(foreign.directory(owner).entries().isEmpty());
        } finally {
            foreign.close();
        }
        var changes = new java.util.ArrayList<MysqlStore.Change>();
        for (int i = 0; i < 36; i++) changes.add(new MysqlStore.Change(null, Fixtures.state(1, 0)));
        store.save(changes);
        var first =
                store.directory(
                        new SpawnerDirectory(
                                Fixtures.OWNER, SpawnerDirectory.Scope.OWNED, "zombie", 1));
        var second =
                store.directory(
                        new SpawnerDirectory(
                                Fixtures.OWNER, SpawnerDirectory.Scope.OWNED, "zombie", 2));
        assertEquals(36, first.entries().size());
        assertTrue(first.more());
        assertEquals(2, second.entries().size());
        assertFalse(second.more());
        assertTrue(first.entries().stream().noneMatch(second.entries()::contains));
    }

    @Test
    void settingsSurviveUpdatesSalesOwnershipTransferAndMiningRollback() throws Exception {
        var before = Fixtures.state(2, 60).configure("Farm Süd", true);
        store.save(List.of(new MysqlStore.Change(null, before)));
        assertEquals(before, store.load(before.id()));
        var sale = SalePlanner.plan(before, Fixtures.zombie(), Fixtures.OWNER, "Owner", 40, 2);
        store.beginSale(before, before, sale);
        var refunded = store.restoreSale(sale.id());
        assertEquals(before.label(), refunded.label());
        assertTrue(refunded.paused());
        assertEquals(before.stock(), refunded.stock());
        var transferred = refunded.transferTo(Fixtures.MANAGER, "Manager");
        store.save(List.of(new MysqlStore.Change(refunded, transferred)));
        assertEquals(transferred, store.load(before.id()));
        var empty = transferred.withStock(Map.of());
        store.save(List.of(new MysqlStore.Change(transferred, empty)));
        var mine =
                new Transfer(
                        UUID.randomUUID(), Fixtures.MANAGER, "MINE", empty, null, "2 zombie", 1);
        store.transfer(empty, mine);
        assertNull(store.load(empty.id()));
        var restored = store.resolve(mine, false);
        assertEquals(empty.label(), restored.label());
        assertTrue(restored.paused());
        assertEquals(restored, store.load(empty.id()));
        var reset = restored.configure("", false);
        store.save(List.of(new MysqlStore.Change(restored, reset)));
        assertEquals(reset, store.load(reset.id()));
    }

    @Test
    void additiveSettingsTableCanBeCreatedForAnExistingInventory() throws Exception {
        var before = insert(17);
        try (var connection = data.getConnection();
                var statement = connection.createStatement()) {
            statement.execute("DROP TABLE es_settings");
        }
        store.initialize();
        assertEquals(before, store.load(before.id()));
        assertEquals(
                before,
                store.directory(
                                new SpawnerDirectory(
                                        Fixtures.OWNER, SpawnerDirectory.Scope.OWNED, "", 1))
                        .entries()
                        .getFirst());
    }

    @Test
    void staleBatchRollsBackEarlierWrites() throws Exception {
        var before = insert(60);
        var second = insert(10);
        var wrong =
                new SpawnerState(
                        second.id(),
                        second.position(),
                        second.type(),
                        1,
                        second.owner(),
                        second.ownerName(),
                        second.trusted(),
                        second.stock(),
                        0,
                        200,
                        999);
        assertThrows(
                Exception.class,
                () ->
                        store.save(
                                List.of(
                                        new MysqlStore.Change(before, before.withStock(Map.of())),
                                        new MysqlStore.Change(wrong, wrong.withStock(Map.of())))));
        assertEquals(before, store.load(before.id()));
        assertEquals(second, store.load(second.id()));
        assertFalse(store.healthy());
        store.heartbeat();
        assertTrue(store.healthy());
    }

    @Test
    void duplicateServerInstanceIsRejectedAndOtherInstanceCannotReadRows() throws Exception {
        var state = insert(1);
        var duplicate = new MysqlStore(data, instance);
        assertThrows(Exception.class, duplicate::initialize);
        var other = new MysqlStore(data, UUID.randomUUID());
        try {
            other.initialize();
            assertNull(other.load(state.id()));
        } finally {
            other.close();
        }
    }

    @Test
    void transferSurvivesRestartAndRollbackRestoresInventoryCount() throws Exception {
        var before = insert(0);
        var after = before.change(3, before.trusted(), before.stock(), 0, 200);
        var transfer =
                new Transfer(
                        UUID.randomUUID(), Fixtures.OWNER, "STACK", before, after, "+2 zombie", 1);
        store.transfer(before, transfer);
        assertEquals(List.of(transfer), store.recovery().transfers());
        assertEquals(3, store.load(before.id()).count());
        var restored = store.resolve(transfer, false);
        assertEquals(1, restored.count());
        assertTrue(restored.revision() > after.revision());
        assertTrue(store.recovery().transfers().isEmpty());
        assertThrows(Exception.class, () -> store.resolve(transfer, true));
    }

    @Test
    void deletedSpawnerCanBeRestoredFromMiningJournal() throws Exception {
        var before = insert(0);
        var transfer =
                new Transfer(
                        UUID.randomUUID(), Fixtures.OWNER, "MINE", before, null, "1 zombie", 1);
        store.transfer(before, transfer);
        assertNull(store.load(before.id()));
        assertEquals(before.count(), store.resolve(transfer, false).count());
    }

    @Test
    void anotherInstanceCannotConfirmForeignPayments() throws Exception {
        Sale sale = reserve();
        var other = new MysqlStore(data, UUID.randomUUID());
        try {
            other.initialize();
            assertThrows(
                    Exception.class,
                    () -> other.paid(sale.id(), sale.payments().getFirst().transactionId()));
            assertFalse(store.sale(sale.id()).anyPaid());
        } finally {
            other.close();
        }
    }

    @Test
    void saleReservationAndRefundAreAtomicAndDoNotDiscardOtherLoot() throws Exception {
        var before = insert(60);
        var sale = SalePlanner.plan(before, Fixtures.zombie(), Fixtures.MANAGER, "Manager", 40, 2);
        store.beginSale(before, before, sale);
        assertTrue(store.load(before.id()).stock().isEmpty());
        var empty = store.load(before.id());
        var produced = empty.withStock(Map.of("ROTTEN_FLESH", 4L));
        store.save(List.of(new MysqlStore.Change(empty, produced)));
        assertEquals(64, store.restoreSale(sale.id()).total());
        assertTrue(store.recovery().sales().isEmpty());
    }

    @Test
    void paymentCompletionRequiresAllPartsAndRefundCannotFollowPartialPayment() throws Exception {
        var before = insert(60);
        var sale = SalePlanner.plan(before, Fixtures.zombie(), Fixtures.MANAGER, "Manager", 40, 2);
        store.beginSale(before, before, sale);
        store.paid(sale.id(), sale.payments().getFirst().transactionId());
        assertThrows(Exception.class, () -> store.finishSale(sale.id()));
        assertThrows(Exception.class, () -> store.restoreSale(sale.id()));
        store.paid(sale.id(), sale.payments().getLast().transactionId());
        store.finishSale(sale.id());
        assertEquals("DONE", store.sale(sale.id()).status());
    }

    static class FakeEconomy implements EconomyGateway {
        final Map<UUID, BigDecimal> booked = new HashMap<>();
        final Map<UUID, BigDecimal> balances = new HashMap<>();
        boolean failAfterApply;
        UUID reject;

        public CompletableFuture<Result> deposit(
                UUID transaction, UUID player, String name, BigDecimal amount, String reason) {
            if (booked.containsKey(transaction))
                return CompletableFuture.completedFuture(Result.DUPLICATE);
            if (player.equals(reject)) return CompletableFuture.completedFuture(Result.REJECTED);
            booked.put(transaction, amount);
            balances.merge(player, amount, BigDecimal::add);
            if (failAfterApply) {
                failAfterApply = false;
                return CompletableFuture.failedFuture(
                        new IllegalStateException("Verbindung nach Gutschrift unterbrochen"));
            }
            return CompletableFuture.completedFuture(Result.OK);
        }

        public String format(BigDecimal value) {
            return value.toPlainString();
        }
    }

    Sale reserve() throws Exception {
        var before = insert(60);
        var sale = SalePlanner.plan(before, Fixtures.zombie(), Fixtures.MANAGER, "Manager", 40, 2);
        store.beginSale(before, before, sale);
        return sale;
    }

    CompletableFuture<SaleProcessor.Outcome> process(UUID id, FakeEconomy economy) {
        var result = new CompletableFuture<SaleProcessor.Outcome>();
        new SaleProcessor(
                        io,
                        store,
                        economy,
                        (outcome, failure) -> {
                            if (failure != null) result.completeExceptionally(failure);
                            else result.complete(outcome);
                        })
                .start(id);
        return result;
    }

    @Test
    void idempotentRetryAfterUnknownResultNeverPaysOwnerTwice() throws Exception {
        Sale sale = reserve();
        var economy = new FakeEconomy();
        economy.failAfterApply = true;
        assertThrows(
                java.util.concurrent.ExecutionException.class,
                () -> process(sale.id(), economy).get(5, TimeUnit.SECONDS));
        assertEquals("PENDING", store.sale(sale.id()).status());
        assertFalse(store.sale(sale.id()).anyPaid());
        assertEquals(
                SaleProcessor.Status.DONE,
                process(sale.id(), economy).get(5, TimeUnit.SECONDS).status());
        assertEquals(new BigDecimal("5.40000000"), economy.balances.get(Fixtures.OWNER));
        assertEquals(new BigDecimal("3.60000000"), economy.balances.get(Fixtures.MANAGER));
        assertEquals(2, economy.booked.size());
    }

    @Test
    void rejectedSecondPaymentStaysReservedAndRetriesOnlyUnpaidPart() throws Exception {
        Sale sale = reserve();
        var economy = new FakeEconomy();
        economy.reject = Fixtures.MANAGER;
        assertEquals(
                SaleProcessor.Status.PENDING,
                process(sale.id(), economy).get(5, TimeUnit.SECONDS).status());
        assertTrue(store.sale(sale.id()).payments().getFirst().paid());
        assertTrue(store.load(sale.spawnerId()).stock().isEmpty());
        economy.reject = null;
        assertEquals(
                SaleProcessor.Status.DONE,
                process(sale.id(), economy).get(5, TimeUnit.SECONDS).status());
        assertEquals(2, economy.booked.size());
        assertEquals(new BigDecimal("5.40000000"), economy.balances.get(Fixtures.OWNER));
    }

    @Test
    void rejectionBeforeAnyPaymentRestoresLoot() throws Exception {
        Sale sale = reserve();
        var economy = new FakeEconomy();
        economy.reject = Fixtures.OWNER;
        assertEquals(
                SaleProcessor.Status.RESTORED,
                process(sale.id(), economy).get(5, TimeUnit.SECONDS).status());
        assertEquals(60, store.load(sale.spawnerId()).total());
        assertTrue(economy.booked.isEmpty());
    }
}
