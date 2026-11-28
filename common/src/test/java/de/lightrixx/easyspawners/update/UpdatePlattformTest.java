package de.lightrixx.easyspawners.update;

import de.lightrixx.easyspawners.core.UpdateKonfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.CompletionException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class UpdatePlattformTest {
    @TempDir
    Path directory;

    @Test
    void alteServerWaehlenNurIhreVarianteUndLehnenEineModerneJarAb() throws Exception {
        String legacyName = "EasySpawners-v0.2.0-paper-1.21.jar";
        String base = "https://github.com/example/EasySpawners/releases/download/v0.2.0/";
        String json = "[{\"draft\":false,\"tag_name\":\"v0.2.0\",\"assets\":["
                + "{\"name\":\"EasySpawners-v0.2.0-paper.jar\",\"browser_download_url\":\"" + base + "modern.jar\"},"
                + "{\"name\":\"" + legacyName + "\",\"browser_download_url\":\"" + base + "legacy.jar\"},"
                + "{\"name\":\"SHA256SUMS.txt\",\"browser_download_url\":\"" + base + "SHA256SUMS.txt\"}]}]";
        byte[] modernJar;
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("plugin.yml"));
            zip.write(("name: EasySpawners\nversion: v0.2.0\n"
                    + "main: de.lightrixx.easyspawners.EasySpawnersPlugin\napi-version: '26.1'\n")
                    .getBytes(StandardCharsets.UTF_8));
        }
        modernJar = bytes.toByteArray();
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(modernJar));
        UpdateService.Transport transport = (uri, maximum) -> uri.getHost().equals("api.github.com")
                ? json.getBytes(StandardCharsets.UTF_8)
                : uri.getPath().endsWith(".txt") ? (sha + "  " + legacyName + "\n").getBytes(StandardCharsets.UTF_8) : modernJar;
        var config = new UpdateKonfiguration("example/EasySpawners", "Release", true, 60, true);
        try (var service = new UpdateService("v0.1.0", transport, "paper-1.21")) {
            assertEquals(legacyName, service.check(config).join().candidate().name());
            assertThrows(CompletionException.class, () -> service.stage(config, directory, "EasySpawners.jar").join());
            assertFalse(Files.exists(directory.resolve("EasySpawners.jar")));
        }
        try (var service = new UpdateService("v0.1.0", transport, "paper")) {
            assertEquals("EasySpawners-v0.2.0-paper.jar", service.check(config).join().candidate().name());
        }
    }
}
