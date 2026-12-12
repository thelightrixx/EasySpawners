package de.lightrixx.easyspawners.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.yaml.snakeyaml.Yaml;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

class SpawnerConfigurationTest {
    @TempDir Path folder;

    @Test
    void realTemplatesAddControlsAndDescriptionsWithoutOverwritingAdministratorValues()
            throws Exception {
        Files.createDirectory(folder.resolve("config"));
        String oldGui =
                "title: 'Mein Menü'\nbuttons:\n  sell:\n    slot: 46\n  close:\n    slot: 51\n";
        Files.writeString(folder.resolve("config/gui.yml"), oldGui);
        Files.writeString(folder.resolve("config/messages.yml"), "prefix: '<gold>Mein Server: '\n");
        var templates = new LinkedHashMap<String, String>();
        for (String file : new String[] {"gui.yml", "messages.yml"}) {
            templates.put(
                    file,
                    Files.readString(Path.of("../paper/src/main/resources/config").resolve(file)));
        }
        var prepared = KonfigurationsDateien.vorbereiten(folder, templates);
        var gui = new Yaml().<Map<String, Object>>load(prepared.inhalte().get("gui.yml"));
        var buttons = (Map<?, ?>) gui.get("buttons");
        assertEquals("Mein Menü", gui.get("title"));
        assertEquals(46, ((Map<?, ?>) buttons.get("sell")).get("slot"));
        assertEquals(51, ((Map<?, ?>) buttons.get("close")).get("slot"));
        assertEquals(0, ((Map<?, ?>) buttons.get("overview")).get("slot"));
        assertEquals(8, ((Map<?, ?>) buttons.get("production")).get("slot"));
        assertTrue(gui.containsKey("overview"));
        assertTrue(gui.containsKey("info"));
        assertTrue(((Map<?, ?>) gui.get("loot")).get("owner") instanceof java.util.List<?>);
        assertTrue(((Map<?, ?>) gui.get("sale")).get("manager") instanceof java.util.List<?>);
        var messages = new Yaml().<Map<String, Object>>load(prepared.inhalte().get("messages.yml"));
        assertEquals("<gold>Mein Server: ", messages.get("prefix"));
        assertTrue(messages.containsKey("production-paused"));
        assertTrue(messages.containsKey("loot-unavailable"));
        assertTrue(messages.containsKey("standard-menu"));
        assertEquals(oldGui, Files.readString(folder.resolve("config/gui.yml")));
        prepared.speichern();
        assertEquals(
                oldGui, Files.readString(folder.resolve("config/gui.yml.vor-config-update.bak")));
    }
}
