package de.lightrixx.easyspawners.service;

import static org.junit.jupiter.api.Assertions.*;

import de.lightrixx.easyspawners.Fixtures;
import de.lightrixx.easyspawners.model.SpawnerState;
import de.lightrixx.easyspawners.model.SpawnerType;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

class ProductionTest {
    private SpawnerState run(SpawnerState state, int seconds) {
        Random random = new Random(42);
        var type = Fixtures.zombie();
        for (int i = 0; i < seconds; i++)
            state = Production.advance(state, type, 20, 200, 800, 8, random);
        return state;
    }

    @Test
    void zombieTargetIsSixtyFleshPerHour() {
        assertEquals(60.0, Fixtures.zombie().itemsPerHour(), 1e-10);
        var state = run(Fixtures.state(1, 0), 3600);
        assertEquals(60.0, state.total() + state.credit(), 1e-8);
        assertTrue(state.total() >= 59, "Rest des letzten Zyklus darf erhalten bleiben");
    }

    @Test
    void stackScalesLinearlyWithoutRoundingLoss() {
        var state = run(Fixtures.state(64, 0), 3600);
        assertEquals(3840.0, state.total() + state.credit(), 1e-7);
    }

    @Test
    void capacityStopsProductionAndDoesNotAccumulateFutureCredit() {
        var state = run(Fixtures.state(1, 0), 9 * 3600);
        assertEquals(480, state.total());
        assertEquals(0, state.credit());
        assertSame(state, run(state, 60));
        state = state.withStock(Map.of());
        var after = Production.advance(state, Fixtures.zombie(), 20, 200, 800, 8, new Random(1));
        assertEquals(0, after.total());
        assertTrue(after.credit() < 1);
    }

    @Test
    void pausePreservesLootAndProgressAndResumeContinuesWithoutCatchup() {
        var before = run(Fixtures.state(2, 17), 15).configure("Farm Nord", true);
        assertSame(before, run(before, 7200));
        var resumed = before.configure(before.label(), false);
        var after = run(resumed, 60);
        assertEquals(before.total() + before.credit() + 2.0, after.total() + after.credit(), 1e-8);
        assertEquals("Farm Nord", after.label());
        assertFalse(after.paused());
    }

    @Test
    void wildSpawnerNeverProduces() {
        var base = Fixtures.state(1, 0);
        var wild =
                new SpawnerState(
                        base.id(),
                        base.position(),
                        base.type(),
                        1,
                        null,
                        "",
                        Set.of(),
                        Map.of(),
                        0,
                        200,
                        0);
        assertSame(wild, run(wild, 10000));
    }

    @Test
    void fractionalProgressSurvivesCheckpointSnapshot() {
        var state = run(Fixtures.state(1, 0), 15);
        assertEquals(0.25, state.total() + state.credit(), 1e-9);
        state =
                de.lightrixx.easyspawners.storage.StateCodec.decode(
                        de.lightrixx.easyspawners.storage.StateCodec.encode(state));
        assertEquals(60, run(state, 3585).total() + run(state, 3585).credit(), 1e-7);
    }

    @Test
    void profilesNormalizeIncomeByItemPrices() {
        var expensive =
                new SpawnerType(
                        "blaze",
                        "BLAZE",
                        "Blaze",
                        new BigDecimal("9.00"),
                        List.of(new SpawnerType.Loot("BLAZE_ROD", new BigDecimal("0.75"), 1)));
        assertEquals(12, expensive.itemsPerHour(), 1e-10);
        assertEquals(96, expensive.capacity(1, 8));
        assertEquals(30720, Fixtures.zombie().capacity(64, 8));
    }

    @Test
    void negativeTicksAndNonFiniteStateAreRejected() {
        var base = Fixtures.state(1, 0);
        assertThrows(
                IllegalArgumentException.class,
                () -> Production.advance(base, Fixtures.zombie(), 0, 200, 800, 8, new Random()));
        assertThrows(
                IllegalArgumentException.class,
                () -> base.change(1, base.trusted(), Map.of(), Double.NaN, 0));
        assertThrows(
                ArithmeticException.class,
                () -> base.withStock(Map.of("BONE", Long.MAX_VALUE, "ARROW", 1L)));
    }

    @Test
    void negativeChunkCoordinatesAndSphericalDistanceAreCorrect() {
        var p = Fixtures.state(1, 0).position();
        assertEquals(-2, p.chunkX());
        assertEquals(1, p.chunkZ());
        assertEquals(0, p.distanceSquared(-16.5, -29.5, 31.5));
        assertEquals(256, p.distanceSquared(-.5, -29.5, 31.5));
    }

    @Test
    void oneHundredThousandLogicalSpawnersConserveHourlyProduction(
            org.junit.jupiter.api.TestReporter reporter) {
        var type = Fixtures.zombie();
        var random = new Random(123);
        var states = new java.util.ArrayList<SpawnerState>();
        for (int remaining = 100000; remaining > 0; remaining -= Math.min(64, remaining))
            states.add(Fixtures.state(Math.min(64, remaining), 0));
        long start = System.nanoTime();
        for (int second = 0; second < 3600; second++)
            for (int i = 0; i < states.size(); i++) {
                states.set(i, Production.advance(states.get(i), type, 20, 200, 800, 8, random));
            }
        double total = states.stream().mapToDouble(state -> state.total() + state.credit()).sum();
        assertEquals(6000000.0, total, .001);
        reporter.publishEntry(
                "Reine Produktionssimulation: 100000 logische Spawner, 1563 Stacks, 1 Spielstunde",
                String.format(
                        java.util.Locale.ROOT,
                        "%.3f Sekunden; ohne Bukkit, MySQL oder Netzwerk",
                        (System.nanoTime() - start) / 1.0e9));
    }
}
