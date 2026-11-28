package de.lightrixx.easyspawners.model;

import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public record SpawnerState(
        UUID id,
        BlockPosition position,
        String type,
        int count,
        UUID owner,
        String ownerName,
        Set<UUID> trusted,
        Map<String, Long> stock,
        double credit,
        int remainingTicks,
        long revision) {
    public SpawnerState {
        Objects.requireNonNull(id);
        Objects.requireNonNull(position);
        Objects.requireNonNull(type);
        if (!type.matches("[a-z0-9_]{1,48}")
                || count < 1
                || count > 4096
                || revision < 0
                || !Double.isFinite(credit)
                || credit < 0
                || remainingTicks < 0) {
            throw new IllegalArgumentException("Ungültiger Spawner-Zustand.");
        }
        ownerName = ownerName == null ? "" : ownerName;
        if (ownerName.length() > 64) throw new IllegalArgumentException("Besitzername zu lang.");
        trusted = Set.copyOf(trusted);
        stock = Map.copyOf(stock);
        for (var entry : stock.entrySet()) {
            if (!entry.getKey().matches("[A-Z0-9_]{1,64}") || entry.getValue() <= 0) {
                throw new IllegalArgumentException("Ungültiger Lootbestand.");
            }
        }
        total(stock);
    }

    public static long total(Map<String, Long> stock) {
        long sum = 0;
        for (long quantity : stock.values()) sum = Math.addExact(sum, quantity);
        return sum;
    }

    public long total() {
        return total(stock);
    }

    public boolean canManage(UUID player) {
        return owner == null || owner.equals(player) || trusted.contains(player);
    }

    public boolean isOwner(UUID player) {
        return owner != null && owner.equals(player);
    }

    public SpawnerState change(
            int units, Set<UUID> access, Map<String, Long> items, double rest, int ticks) {
        return new SpawnerState(
                id,
                position,
                type,
                units,
                owner,
                ownerName,
                access,
                items,
                rest,
                ticks,
                Math.incrementExact(revision));
    }

    public SpawnerState withStock(Map<String, Long> items) {
        return change(count, trusted, items, credit, remainingTicks);
    }
}
