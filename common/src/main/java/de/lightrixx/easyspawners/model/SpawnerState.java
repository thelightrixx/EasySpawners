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
        long revision,
        String label,
        boolean paused) {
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
        // Alte Journale enthalten noch keinen Namen und keinen Pausenschalter.
        label = label == null ? "" : label;
        if (!label.isEmpty()
                && (!label.matches("[\\p{L}\\p{N} _.-]{1,32}") || !label.equals(label.strip()))) {
            throw new IllegalArgumentException(
                    "Spawnernamen brauchen 1–32 Buchstaben, Zahlen, Leerzeichen, Punkte, _ oder -.");
        }
        trusted = Set.copyOf(trusted);
        stock = Map.copyOf(stock);
        for (var entry : stock.entrySet()) {
            if (!entry.getKey().matches("[A-Z0-9_]{1,64}") || entry.getValue() <= 0) {
                throw new IllegalArgumentException("Ungültiger Lootbestand.");
            }
        }
        total(stock);
    }

    public SpawnerState(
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
        this(
                id,
                position,
                type,
                count,
                owner,
                ownerName,
                trusted,
                stock,
                credit,
                remainingTicks,
                revision,
                "",
                false);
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
                Math.incrementExact(revision),
                label,
                paused);
    }

    public SpawnerState withStock(Map<String, Long> items) {
        return change(count, trusted, items, credit, remainingTicks);
    }

    public SpawnerState configure(String name, boolean pause) {
        if (owner == null)
            throw new IllegalArgumentException("Naturspawner haben keine Besitzereinstellungen.");
        return new SpawnerState(
                id,
                position,
                type,
                count,
                owner,
                ownerName,
                trusted,
                stock,
                credit,
                remainingTicks,
                Math.incrementExact(revision),
                name,
                pause);
    }

    /** Der neue Besitzer erhält den vollständigen Bestand, aber keine alten Freigaben. */
    public SpawnerState transferTo(UUID player, String name) {
        Objects.requireNonNull(player);
        if (owner == null || owner.equals(player)) throw new IllegalArgumentException("Ein anderer Besitzer wird benötigt.");
        if (name == null || !name.matches("[A-Za-z0-9_]{1,16}")) throw new IllegalArgumentException("Ungültiger Besitzername.");
        return new SpawnerState(
                id,
                position,
                type,
                count,
                player,
                name,
                Set.of(),
                stock,
                credit,
                remainingTicks,
                Math.incrementExact(revision),
                label,
                paused);
    }

    /** Produktion darf während eines Angebots weiterlaufen; Verwaltungsänderungen machen es ungültig. */
    public boolean sameOwnership(SpawnerState other) {
        return other != null
                && id.equals(other.id)
                && position.equals(other.position)
                && type.equals(other.type)
                && count == other.count
                && Objects.equals(owner, other.owner)
                && trusted.equals(other.trusted)
                && label.equals(other.label)
                && paused == other.paused;
    }
}
