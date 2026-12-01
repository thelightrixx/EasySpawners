package de.lightrixx.easyspawners.core;

import static org.junit.jupiter.api.Assertions.*;

import de.lightrixx.easyspawners.Fixtures;
import de.lightrixx.easyspawners.model.SpawnerDirectory;

import org.junit.jupiter.api.Test;

class SpawnerSettingsTest {
    @Test
    void managementChangesInvalidateOffersWhileProductionDoesNot() {
        var state = Fixtures.state(2, 11).configure("Nord", false);
        assertFalse(state.sameOwnership(state.configure("Süd", false)));
        assertFalse(state.sameOwnership(state.configure("Nord", true)));
        assertTrue(state.sameOwnership(state.withStock(java.util.Map.of("ROTTEN_FLESH", 20L))));
        var next = state.configure("Nord", true).transferTo(Fixtures.MANAGER, "Manager");
        assertEquals("Nord", next.label());
        assertTrue(next.paused());
        assertTrue(next.trusted().isEmpty());
    }

    @Test
    void namesAreBoundedPlainTextAndSearchTreatsWildcardsLiterally() {
        var state = Fixtures.state(2, 11);
        for (String invalid :
                java.util.List.of(" ", " Nord", "Nord ", "<red>Farm", "A\nB", "A".repeat(33))) {
            assertThrows(IllegalArgumentException.class, () -> state.configure(invalid, false));
        }
        assertEquals("Höhle 2._-", state.configure("Höhle 2._-", true).label());
        var request =
                new SpawnerDirectory(
                        Fixtures.OWNER, SpawnerDirectory.Scope.OWNED, "  NORD_!%  ", 1);
        assertEquals("nord_!%", request.search());
        assertEquals("%nord!_!!!%%", request.sqlSearch());
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new SpawnerDirectory(
                                Fixtures.OWNER, SpawnerDirectory.Scope.OWNED, "x".repeat(49), 1));
        assertThrows(
                IllegalArgumentException.class,
                () -> new SpawnerDirectory(Fixtures.OWNER, SpawnerDirectory.Scope.OWNED, "", 0));
    }
}
