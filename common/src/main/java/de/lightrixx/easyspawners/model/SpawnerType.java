package de.lightrixx.easyspawners.model;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;

public final class SpawnerType {
    private final String id, entity, name;
    private final BigDecimal moneyPerHour;
    private final List<Loot> loot;
    private final Map<String, Loot> prices;
    private final double itemsPerHour;
    private final int totalWeight;

    public record Loot(String material, BigDecimal price, int weight) {
        public Loot {
            if (price == null
                    || price.signum() <= 0
                    || price.precision() > 24
                    || weight < 1
                    || weight > 10000) {
                throw new IllegalArgumentException("Ungültiger Lootpreis oder Gewicht.");
            }
        }
    }

    public SpawnerType(
            String id, String entity, String name, BigDecimal moneyPerHour, List<Loot> loot) {
        loot = List.copyOf(loot);
        if (!id.matches("[a-z0-9_]{1,48}")
                || name.isBlank()
                || name.length() > 128
                || moneyPerHour.signum() <= 0
                || loot.isEmpty()
                || loot.size() > 128) {
            throw new IllegalArgumentException("Ungültiges Spawner-Profil: " + id);
        }
        if (loot.stream().map(Loot::material).distinct().count() != loot.size()) {
            throw new IllegalArgumentException("Doppelte Lootart: " + id);
        }
        BigDecimal weighted = BigDecimal.ZERO;
        int weights = 0;
        for (Loot item : loot) {
            weighted = weighted.add(item.price().multiply(BigDecimal.valueOf(item.weight())));
            weights += item.weight();
        }
        this.id = id;
        this.entity = entity;
        this.name = name;
        this.moneyPerHour = moneyPerHour;
        this.loot = loot;
        this.totalWeight = weights;
        this.itemsPerHour =
                moneyPerHour
                        .multiply(BigDecimal.valueOf(weights))
                        .divide(weighted, MathContext.DECIMAL64)
                        .doubleValue();
        this.prices =
                loot.stream()
                        .collect(
                                java.util.stream.Collectors.toUnmodifiableMap(
                                        Loot::material, value -> value));
    }

    public String id() {
        return id;
    }

    public String entity() {
        return entity;
    }

    public String name() {
        return name;
    }

    public BigDecimal moneyPerHour() {
        return moneyPerHour;
    }

    public List<Loot> loot() {
        return loot;
    }

    public double itemsPerHour() {
        return itemsPerHour;
    }

    public long capacity(int count, double hours) {
        return Math.multiplyExact(Math.max(1L, (long) Math.ceil(itemsPerHour() * hours)), count);
    }

    public String roll(RandomGenerator random) {
        int ticket = random.nextInt(totalWeight);
        for (Loot item : loot) {
            ticket -= item.weight();
            if (ticket < 0) return item.material();
        }
        throw new IllegalStateException("Lootgewicht inkonsistent.");
    }

    public BigDecimal value(Map<String, Long> stock) {
        BigDecimal sum = BigDecimal.ZERO;
        for (var entry : stock.entrySet()) {
            Loot item = prices.get(entry.getKey());
            if (item == null)
                throw new IllegalArgumentException(
                        "Kein Preis für gespeicherten Loot: " + entry.getKey());
            sum = sum.add(item.price().multiply(BigDecimal.valueOf(entry.getValue())));
        }
        return sum;
    }
}
