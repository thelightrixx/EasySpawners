package de.lightrixx.easyspawners.model;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/** Die Übersicht bleibt auch bei großen Beständen auf eine begrenzte Seite beschränkt. */
public record SpawnerDirectory(UUID player, Scope scope, String search, int page) {
    public static final int PAGE_SIZE = 36;

    public enum Scope {
        OWNED,
        TRUSTED
    }

    public SpawnerDirectory {
        Objects.requireNonNull(player);
        Objects.requireNonNull(scope);
        search = Objects.requireNonNull(search).strip().toLowerCase(Locale.ROOT);
        if (search.length() > 48
                || search.codePoints().anyMatch(Character::isISOControl)
                || page < 1
                || page > 10000) {
            throw new IllegalArgumentException("Suche bis 48 Zeichen und Seite 1–10000 erwartet.");
        }
    }

    public boolean includes(SpawnerState state) {
        boolean access =
                scope == Scope.OWNED
                        ? state.isOwner(player)
                        : state.owner() != null
                                && !state.isOwner(player)
                                && state.trusted().contains(player);
        return access
                && (search.isEmpty()
                        || state.label().toLowerCase(Locale.ROOT).contains(search)
                        || state.type().toLowerCase(Locale.ROOT).contains(search));
    }

    /** LIKE-Metazeichen werden als normaler Suchtext behandelt. */
    public String sqlSearch() {
        return "%" + search.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }
}
