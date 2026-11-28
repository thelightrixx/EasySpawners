package de.lightrixx.easyspawners.update;

import static org.junit.jupiter.api.Assertions.*;

import de.lightrixx.easyspawners.core.UpdateKonfiguration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

class UpdateServiceTest {
    private static final String REPOSITORY = "example/EasySpawners";
    private static final String BASE = "https://github.com/" + REPOSITORY + "/releases/download/";
    @TempDir Path folder;

    @Test
    void reloadDuringDownloadPreservesExistingStagedJarAndClearsOldStatus() throws Exception {
        byte[] jar = jar("v0.1.1-alpha");
        var downloading = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        Files.writeString(folder.resolve("MeinPlugin.jar"), "vorher");
        try (var service = new UpdateService("v0.1.0-alpha", (uri, limit) -> {
            if (uri.getPath().contains("/repos/")) return ("[" + release("v0.1.1-alpha", true) + "]").getBytes(StandardCharsets.UTF_8);
            if (uri.getPath().endsWith("SHA256SUMS.txt")) return (checksum(jar) + "  EasySpawners-v0.1.1-alpha-paper.jar\n").getBytes(StandardCharsets.UTF_8);
            downloading.countDown(); assertTrue(resume.await(5, TimeUnit.SECONDS));
            return jar;
        })) {
            var result = service.stage(config("Alpha"), folder, "MeinPlugin.jar");
            assertTrue(downloading.await(5, TimeUnit.SECONDS));
            try { service.invalidate(); } finally { resume.countDown(); }
            assertThrows(CompletionException.class, result::join);
            assertEquals("vorher", Files.readString(folder.resolve("MeinPlugin.jar")));
            assertNull(service.status().candidate());
            assertEquals("noch nicht geprüft", service.status().text());
        }
    }

    private static UpdateKonfiguration config(String channel) {
        return new UpdateKonfiguration(REPOSITORY, channel, true, 60, true);
    }

    private static String release(String version, boolean complete) {
        return "{\"draft\":false,\"tag_name\":\""
                + version
                + "\",\"assets\":["
                + "{\"name\":\"EasySpawners-"
                + version
                + "-paper.jar\",\"browser_download_url\":\""
                + BASE
                + version
                + "/plugin.jar\"}"
                + (complete
                        ? ",{\"name\":\"SHA256SUMS.txt\",\"browser_download_url\":\""
                                + BASE
                                + version
                                + "/SHA256SUMS.txt\"}"
                        : "")
                + "]}";
    }

    @Test
    void unsetRepositoryDoesNotUseNetwork() {
        try (var service =
                new UpdateService(
                        "v0.1.0-alpha",
                        (uri, limit) -> {
                            throw new AssertionError("Kein Netzwerk erwartet");
                        })) {
            var status = service.check(new UpdateKonfiguration("", "Alpha", true, 60, true)).join();
            assertNull(status.candidate());
            assertTrue(status.text().contains("nicht eingerichtet"));
        }
    }

    @Test
    void selectsNewestCompleteReleaseAllowedByChannel() {
        String json =
                "["
                        + release("v0.2.0-alpha", true)
                        + ","
                        + release("v0.1.1", true)
                        + ","
                        + release("v9.0.0", false)
                        + "]";
        try (var service =
                new UpdateService(
                        "v0.1.0-alpha", (uri, limit) -> json.getBytes(StandardCharsets.UTF_8))) {
            assertEquals(
                    "v0.1.1", service.check(config("Release")).join().candidate().version().voll());
            assertEquals(
                    "v0.2.0-alpha",
                    service.check(config("Alpha")).join().candidate().version().voll());
        }
    }

    @Test
    void updateFolderCannotReplaceTheRunningJar() throws Exception {
        byte[] jar = jar("v0.1.1-alpha");
        Path original = folder.resolve("EasySpawners.jar");
        Files.writeString(original, "laufende JAR");
        try (var service = service(jar, checksum(jar), release("v0.1.1-alpha", true))) {
            assertThrows(CompletionException.class,
                    () -> service.stage(config("Alpha"), folder, "EasySpawners.jar", original).join());
            assertEquals("laufende JAR", Files.readString(original));
        }
    }

    @Test
    void stagesVerifiedJarUnderInstalledFilename() throws Exception {
        byte[] jar = jar("v0.1.1-alpha");
        try (var service = service(jar, checksum(jar), release("v0.1.1-alpha", true))) {
            var status = service.stage(config("Alpha"), folder, "MeinPlugin.jar").join();
            assertArrayEquals(jar, Files.readAllBytes(folder.resolve("MeinPlugin.jar")));
            assertTrue(status.text().contains("Neustart"));
            try (var entries = Files.list(folder)) {
                assertEquals(1, entries.count());
            }
        }
    }

    @Test
    void corruptDownloadDoesNotReplaceExistingStagedFile() throws Exception {
        Files.writeString(folder.resolve("EasySpawners.jar"), "vorher");
        try (var service =
                service(jar("v0.1.1-alpha"), "0".repeat(64), release("v0.1.1-alpha", true))) {
            CompletionException failure =
                    assertThrows(
                            CompletionException.class,
                            () ->
                                    service.stage(config("Alpha"), folder, "EasySpawners.jar")
                                            .join());
            assertTrue(failure.getCause().getMessage().contains("SHA256"));
            assertEquals("vorher", Files.readString(folder.resolve("EasySpawners.jar")));
        }
    }

    @Test
    void rejectsJarWhoseMetadataDoesNotMatchRelease() throws Exception {
        byte[] jar = jar("v0.1.0-alpha");
        try (var service = service(jar, checksum(jar), release("v0.1.1-alpha", true))) {
            assertThrows(
                    CompletionException.class,
                    () -> service.stage(config("Alpha"), folder, "EasySpawners.jar").join());
            assertFalse(Files.exists(folder.resolve("EasySpawners.jar")));
        }
    }

    @Test
    void rejectsAmbiguousChecksumAndPathsOutsideUpdateFolder() throws Exception {
        byte[] jar = jar("v0.1.1-alpha");
        String line = checksum(jar) + "  EasySpawners-v0.1.1-alpha-paper.jar\n";
        try (var service =
                new UpdateService(
                        "v0.1.0-alpha",
                        (uri, limit) ->
                                uri.getHost().equals("api.github.com")
                                        ? ("[" + release("v0.1.1-alpha", true) + "]")
                                                .getBytes(StandardCharsets.UTF_8)
                                        : (line + line).getBytes(StandardCharsets.UTF_8))) {
            assertThrows(
                    CompletionException.class,
                    () -> service.stage(config("Alpha"), folder, "EasySpawners.jar").join());
            assertThrows(
                    CompletionException.class,
                    () -> service.stage(config("Alpha"), folder, "../escape.jar").join());
            assertFalse(Files.exists(folder.resolve("EasySpawners.jar")));
        }
    }

    @Test
    void refusesExternalReleaseAssetHost() {
        String json =
                "["
                        + release("v0.1.1-alpha", true)
                                .replace("https://github.com/", "https://other.invalid/")
                        + "]";
        try (var service =
                new UpdateService(
                        "v0.1.0-alpha", (uri, limit) -> json.getBytes(StandardCharsets.UTF_8))) {
            assertThrows(CompletionException.class, () -> service.check(config("Alpha")).join());
        }
    }

    private static UpdateService service(byte[] jar, String hash, String release) {
        Map<String, byte[]> assets =
                Map.of(
                        "plugin.jar",
                        jar,
                        "SHA256SUMS.txt",
                        (hash + "  EasySpawners-v0.1.1-alpha-paper.jar\n")
                                .getBytes(StandardCharsets.UTF_8));
        return new UpdateService(
                "v0.1.0-alpha",
                (URI uri, int limit) -> {
                    if (uri.getHost().equals("api.github.com"))
                        return ("[" + release + "]").getBytes(StandardCharsets.UTF_8);
                    byte[] bytes =
                            assets.get(uri.getPath().substring(uri.getPath().lastIndexOf('/') + 1));
                    if (bytes == null) throw new IOException("Unbekanntes Asset");
                    return bytes;
                });
    }

    private static String checksum(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static byte[] jar(String version) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("plugin.yml"));
            zip.write(
                    ("name: EasySpawners\nversion: '"
                                    + version
                                    + "'\nmain: de.lightrixx.easyspawners.EasySpawnersPlugin\napi-version: '26.1'\n")
                            .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }
}
