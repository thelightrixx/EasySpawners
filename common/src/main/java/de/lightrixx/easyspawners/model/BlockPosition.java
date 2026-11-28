package de.lightrixx.easyspawners.model;

import java.util.Objects;
import java.util.UUID;

public record BlockPosition(UUID world, int x, int y, int z) {
    public BlockPosition {
        Objects.requireNonNull(world);
    }

    public int chunkX() {
        return x >> 4;
    }

    public int chunkZ() {
        return z >> 4;
    }

    public double distanceSquared(double px, double py, double pz) {
        double dx = x + 0.5 - px, dy = y + 0.5 - py, dz = z + 0.5 - pz;
        return dx * dx + dy * dy + dz * dz;
    }
}
