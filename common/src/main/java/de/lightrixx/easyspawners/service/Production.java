package de.lightrixx.easyspawners.service;

import de.lightrixx.easyspawners.model.SpawnerState;
import de.lightrixx.easyspawners.model.SpawnerType;

import java.util.HashMap;
import java.util.random.RandomGenerator;

public final class Production {
    private Production() {}

    public static SpawnerState advance(
            SpawnerState state,
            SpawnerType type,
            int activeTicks,
            int minCycle,
            int maxCycle,
            double storageHours,
            RandomGenerator random) {
        if (activeTicks < 1 || activeTicks > 20)
            throw new IllegalArgumentException("Ungültiger Tick-Schritt.");
        long capacity = type.capacity(state.count(), storageHours);
        if (state.owner() == null || state.paused() || state.total() >= capacity) return state;
        double credit =
                state.credit() + type.itemsPerHour() * state.count() * activeTicks / 72000.0;
        int remaining = state.remainingTicks() - activeTicks;
        var stock = state.stock();
        if (remaining <= 0) {
            long items = Math.min((long) Math.floor(credit + 1.0e-9), capacity - state.total());
            if (items > 16384) throw new IllegalStateException("Produktionsbudget überschritten.");
            if (items > 0) {
                var updated = new HashMap<>(stock);
                for (long i = 0; i < items; i++)
                    updated.merge(type.roll(random), 1L, Math::addExact);
                stock = updated;
                credit = Math.max(0, credit - items);
                if (SpawnerState.total(stock) >= capacity) credit = 0;
            }
            remaining = random.nextInt(minCycle, maxCycle + 1);
        }
        return state.change(state.count(), state.trusted(), stock, credit, Math.max(0, remaining));
    }
}
