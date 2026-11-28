package de.lightrixx.easyspawners.model;

import java.util.UUID;

/** Ein Welt-/Inventarübergang kann nicht atomar mit MySQL bestätigt werden. */
public record Transfer(
        UUID id,
        UUID actor,
        String operation,
        SpawnerState before,
        SpawnerState after,
        String description,
        long created) {
    public Transfer {
        if (before == null && after == null) throw new IllegalArgumentException("Leerer Übergang.");
        if (description.length() > 512) description = description.substring(0, 512);
    }

    public UUID spawnerId() {
        return before == null ? after.id() : before.id();
    }
}
