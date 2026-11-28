package de.lightrixx.easyspawners.core;

import static org.junit.jupiter.api.Assertions.*;

import de.lightrixx.easyspawners.storage.DateiSicherung;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

class KonfigurationsDateienTest {
    @TempDir Path folder;

    @Test
    void fillsMissingKeysWithoutChangingUserValuesListsOrExtensions() {
        String result =
                KonfigurationsDateien.ergaenzen(
                        """
                # Verbindung
                db:
                  host: localhost
                  port: 3306
                worlds: [world]
                """,
                        """
                db:
                  host: mein-server
                worlds: [survival, nether]
                custom: Grüße
                """);
        var values = new Yaml().<Map<String, Object>>load(result);
        assertEquals(Map.of("host", "mein-server", "port", 3306), values.get("db"));
        assertEquals(java.util.List.of("survival", "nether"), values.get("worlds"));
        assertEquals("Grüße", values.get("custom"));
        assertTrue(result.contains("# Verbindung"));
    }

    @Test
    void rejectsDuplicateKeysAndNonMappingDocuments() {
        assertThrows(RuntimeException.class, () -> KonfigurationsDateien.pruefen("a: 1\na: 2\n"));
        assertThrows(RuntimeException.class, () -> KonfigurationsDateien.pruefen("[a, b]"));
        assertThrows(RuntimeException.class, () -> KonfigurationsDateien.pruefen(""));
    }

    @Test
    void migratesOldPathsAndDatabaseKeysOnlyAfterSuccessfulPreparation() throws Exception {
        String old =
                "mysql:\n  host: db-intern\n  database: wirtschaft\n  username: spiel\n  password: geheim\n  pool-size: 3\ngeneral:\n  stack-limit: 32\n";
        Files.writeString(folder.resolve("config.yml"), old);
        var set =
                KonfigurationsDateien.vorbereiten(
                        folder,
                        Map.of(
                                "general.yml",
                                "speicher:\n  typ: mysql\n  mysql:\n    port: 3306\ngeneral:\n  stack-limit: 64\n"));
        assertFalse(Files.exists(folder.resolve("config/general.yml")));
        var values = new Yaml().<Map<String, Object>>load(set.inhalte().get("general.yml"));
        var storage = (Map<?, ?>) values.get("speicher");
        var mysql = (Map<?, ?>) storage.get("mysql");
        assertEquals("wirtschaft", mysql.get("datenbank"));
        assertEquals("spiel", mysql.get("benutzer"));
        assertEquals("geheim", mysql.get("passwort"));
        assertEquals(3, mysql.get("pool-max"));
        assertEquals(3306, mysql.get("port"));
        assertEquals(Map.of("stack-limit", 32), values.get("general"));
        set.speichern();
        assertEquals(old, Files.readString(folder.resolve("config.yml.vor-config-split.bak")));
        assertFalse(Files.exists(folder.resolve("config.yml")));
        assertEquals(
                set.inhalte().get("general.yml"),
                Files.readString(folder.resolve("config/general.yml")));
    }

    @Test
    void refusesConcurrentLegacyEditsBeforeWritingAnyDestinations() throws Exception {
        Files.writeString(folder.resolve("messages.yml"), "prefix: alt\n");
        var set =
                KonfigurationsDateien.vorbereiten(folder, Map.of("messages.yml", "prefix: neu\n"));
        Files.writeString(folder.resolve("messages.yml"), "prefix: bearbeitet\n");
        assertThrows(IOException.class, set::speichern);
        assertFalse(Files.exists(folder.resolve("config/messages.yml")));
        assertEquals("prefix: bearbeitet\n", Files.readString(folder.resolve("messages.yml")));
    }

    @Test
    void malformedCurrentFileIsPreserved() throws Exception {
        Files.createDirectories(folder.resolve("config"));
        Path file = folder.resolve("config/general.yml");
        String broken = "setting: [broken\n";
        Files.writeString(file, broken);
        assertThrows(
                RuntimeException.class,
                () ->
                        KonfigurationsDateien.vorbereiten(
                                folder, Map.of("general.yml", "setting: true\n")));
        assertEquals(broken, Files.readString(file));
        assertFalse(Files.exists(file.resolveSibling("general.yml.vor-config-update.bak")));
    }

    @Test
    void writesBackupAndRotatesTwoStartupSnapshots() throws Exception {
        Path file = folder.resolve("general.yml");
        Files.writeString(file, "value: vorher\n");
        assertTrue(DateiSicherung.schreiben(file, "value: vorher\n", "value: nachher\n"));
        assertEquals(
                "value: vorher\n",
                Files.readString(folder.resolve("general.yml.vor-config-update.bak")));
        DateiSicherung.bootSnapshot(folder);
        Files.writeString(file, "value: dritter\n");
        DateiSicherung.bootSnapshot(folder);
        assertEquals(
                "value: dritter\n", Files.readString(folder.resolve("general.yml.pre-boot.bak.1")));
        assertEquals(
                "value: nachher\n", Files.readString(folder.resolve("general.yml.pre-boot.bak.2")));
        assertFalse(DateiSicherung.schreiben(file, "value: dritter\n", "value: dritter\n"));
        assertThrows(
                IOException.class, () -> DateiSicherung.schreiben(file, "veraltet", "ersetzt"));
    }

    @Test
    void doesNotLoseKeysWithDifferentYamlTags() {
        String result = KonfigurationsDateien.ergaenzen("foo: 1\n", "1: Zahl\n'1': Text\n");
        var values = new Yaml().<Map<Object, Object>>load(result);
        assertEquals("Zahl", values.get(1));
        assertEquals("Text", values.get("1"));
        assertEquals(1, values.get("foo"));
    }
}
