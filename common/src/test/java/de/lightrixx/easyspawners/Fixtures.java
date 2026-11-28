package de.lightrixx.easyspawners;

import de.lightrixx.easyspawners.model.BlockPosition;
import de.lightrixx.easyspawners.model.SpawnerState;
import de.lightrixx.easyspawners.model.SpawnerType;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class Fixtures {
    public static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    public static final UUID MANAGER = UUID.fromString("00000000-0000-0000-0000-000000000002");

    public static SpawnerType zombie() {
        return new SpawnerType(
                "zombie",
                "ZOMBIE",
                "Zombie",
                new BigDecimal("9.00"),
                List.of(new SpawnerType.Loot("ROTTEN_FLESH", new BigDecimal("0.15"), 1)));
    }

    public static SpawnerState state(int count, long loot) {
        return new SpawnerState(
                UUID.randomUUID(),
                new BlockPosition(UUID.randomUUID(), -17, -30, 31),
                "zombie",
                count,
                OWNER,
                "Owner",
                Set.of(MANAGER),
                loot == 0 ? Map.of() : Map.of("ROTTEN_FLESH", loot),
                0,
                200,
                0);
    }

    private Fixtures() {}
}
