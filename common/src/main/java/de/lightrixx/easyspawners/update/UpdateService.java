package de.lightrixx.easyspawners.update;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import de.lightrixx.easyspawners.core.UpdateKonfiguration;
import de.lightrixx.easyspawners.util.PluginVersion;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.zip.ZipInputStream;

/** Prüft veröffentlichte Assets und bereitet ausschließlich den normalen Neustart vor. */
public final class UpdateService implements AutoCloseable {
    @FunctionalInterface
    public interface Transport {
        byte[] get(URI uri, int maximum) throws Exception;
    }

    public record Candidate(
            String repository, PluginVersion version, String name, URI jar, URI checksums) {}

    public record Status(String text, Candidate candidate, long checkedAt) {}

    private final PluginVersion current;
    private final String platform;
    private final Transport transport;
    private final ThreadPoolExecutor executor;
    private volatile Status status = new Status("noch nicht geprüft", null, 0);
    private long generation;
    private boolean closed;

    /** Verwirft Ergebnisse und Downloads aus dem bisherigen Konfigurationsstand. */
    public synchronized void invalidate() {
        generation++;
        status = new Status("noch nicht geprüft", null, 0);
    }

    private synchronized long generation() {
        return generation;
    }

    private void requireCurrent(long expected) throws IOException {
        if (closed || generation != expected) throw new IOException("Die Update-Einstellungen wurden während des Abrufs geändert.");
    }

    private synchronized Status publish(long expected, Status result) throws IOException {
        requireCurrent(expected);
        status = result;
        return result;
    }

    public UpdateService(String version) {
        this(version, http());
    }

    public UpdateService(String version, Transport transport) {
        this(version, transport, "paper");
    }

    public UpdateService(String version, String platform) {
        this(version, http(), platform);
    }

    public UpdateService(String version, Transport transport, String platform) {
        if (!Set.of("paper", "paper-1.21").contains(platform)) throw new IllegalArgumentException("Unknown platform.");
        this.platform = platform;
        current = PluginVersion.parse(version);
        this.transport = transport;
        executor =
                new ThreadPoolExecutor(
                        1,
                        1,
                        0,
                        TimeUnit.SECONDS,
                        new ArrayBlockingQueue<>(2),
                        task -> {
                            Thread thread = new Thread(task, "EasySpawners-Update");
                            thread.setDaemon(true);
                            return thread;
                        });
    }

    public Status status() {
        return status;
    }

    public CompletableFuture<Status> check(UpdateKonfiguration config) {
        long expected = generation();
        return submit(expected, () -> checkNow(config, expected));
    }

    public CompletableFuture<Status> stage(
            UpdateKonfiguration config, Path updateFolder, String installedFilename) {
        return stage(config, updateFolder, installedFilename, null);
    }

    public CompletableFuture<Status> stage(
            UpdateKonfiguration config, Path updateFolder, String installedFilename, Path original) {
        long expectedGeneration = generation();
        return submit(expectedGeneration,
                () -> {
                    Status checked = checkNow(config, expectedGeneration);
                    Candidate candidate = checked.candidate();
                    if (candidate == null || candidate.version().compareTo(current) <= 0) {
                        return checked;
                    }
                    if (installedFilename.contains("/")
                            || installedFilename.contains("\\")
                            || installedFilename.contains(":")
                            || !installedFilename
                                    .toLowerCase(java.util.Locale.ROOT)
                                    .endsWith(".jar")) {
                        throw new IOException("Ungültiger Zielname für das Update.");
                    }
                    byte[] checksums = transport.get(candidate.checksums(), 128 * 1024);
                    var match =
                            Pattern.compile(
                                            "(?im)^([0-9a-f]{64})[ \\t]+\\*?"
                                                    + Pattern.quote(candidate.name())
                                                    + "[ \\t]*$")
                                    .matcher(new String(checksums, StandardCharsets.UTF_8));
                    if (!match.find())
                        throw new IOException("SHA256-Eintrag fehlt: " + candidate.name());
                    String expected = match.group(1).toLowerCase(java.util.Locale.ROOT);
                    if (match.find()) throw new IOException("Mehrdeutige SHA256-Einträge.");
                    byte[] jar = transport.get(candidate.jar(), 32 * 1024 * 1024);
                    String actual =
                            HexFormat.of()
                                    .formatHex(MessageDigest.getInstance("SHA-256").digest(jar));
                    if (!actual.equals(expected))
                        throw new IOException("SHA256 stimmt nicht; keine Datei vorbereitet.");
                    validateJar(jar, candidate.version().voll(), platform);
                    Path folder = updateFolder.toAbsolutePath().normalize();
                    Path target = folder.resolve(installedFilename).normalize();
                    if (!target.getParent().equals(folder))
                        throw new IOException("Update-Ziel außerhalb des Update-Ordners.");
                    Files.createDirectories(folder);
                    if (original != null && (folder.toRealPath().equals(original.toRealPath().getParent())
                            || Files.isSymbolicLink(target)
                            || (Files.exists(target) && Files.isSameFile(target, original)))) {
                        throw new IOException("Der Update-Ordner darf nicht auf die laufende JAR zeigen.");
                    }
                    Path temp = Files.createTempFile(folder, "EasySpawners-", ".tmp");
                    try {
                        Files.write(temp, jar);
                        synchronized (this) {
                            requireCurrent(expectedGeneration);
                            try {
                                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                            } catch (java.nio.file.AtomicMoveNotSupportedException failure) {
                                org.slf4j.LoggerFactory.getLogger(UpdateService.class)
                                        .warn("Atomarer Update-Dateiersatz nicht unterstützt; verwende Dateiersatz.");
                                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
                            }
                            status = new Status(candidate.version().voll()
                                    + " geprüft und für den nächsten normalen Neustart vorbereitet",
                                    candidate, System.currentTimeMillis());
                            return status;
                        }
                    } finally {
                        Files.deleteIfExists(temp);
                    }
                });
    }

    private Status checkNow(UpdateKonfiguration config, long expected) throws Exception {
        if (config.repository().isEmpty()) {
            return publish(expected,
                    new Status(
                            "GitHub-Repository ist nicht eingerichtet",
                            null,
                            System.currentTimeMillis()));
        }
        URI api =
                URI.create(
                        "https://api.github.com/repos/"
                                + config.repository()
                                + "/releases?per_page=100");
        var releases =
                JsonParser.parseString(
                                new String(
                                        transport.get(api, 2 * 1024 * 1024),
                                        StandardCharsets.UTF_8))
                        .getAsJsonArray();
        Candidate newest = null;
        for (var value : releases) {
            JsonObject release = value.getAsJsonObject();
            if (release.get("draft").getAsBoolean()) continue;
            var version = PluginVersion.tryParse(release.get("tag_name").getAsString());
            if (version.isEmpty() || !accepts(config.channel(), version.get())) continue;
            String name = "EasySpawners-" + version.get().voll() + "-" + platform + ".jar";
            URI jar = null, sums = null;
            for (var element : release.getAsJsonArray("assets")) {
                var asset = element.getAsJsonObject();
                String assetName = asset.get("name").getAsString();
                if (assetName.equals(name))
                    jar = assetUri(asset.get("browser_download_url").getAsString());
                if (assetName.equals("SHA256SUMS.txt"))
                    sums = assetUri(asset.get("browser_download_url").getAsString());
            }
            if (jar != null
                    && sums != null
                    && (newest == null || version.get().compareTo(newest.version()) > 0)) {
                newest = new Candidate(config.repository(), version.get(), name, jar, sums);
            }
        }
        boolean available = newest != null && newest.version().compareTo(current) > 0;
        return publish(expected,
                new Status(
                        available
                                ? "neue Version verfügbar: " + newest.version().voll()
                                : "kein neuerer vollständiger Release gefunden",
                        available ? newest : null,
                        System.currentTimeMillis()));
    }

    private static boolean accepts(String channel, PluginVersion version) {
        return switch (channel) {
            case "Release" -> !version.vorabversion();
            case "Beta" -> !version.kanal().equals("alpha");
            case "Preview" -> Set.of("", "preview", "rc").contains(version.kanal());
            case "RC" -> Set.of("", "rc").contains(version.kanal());
            default -> true;
        };
    }

    private static URI assetUri(String value) throws IOException {
        URI uri = URI.create(value);
        if (!"https".equals(uri.getScheme())
                || uri.getUserInfo() != null
                || uri.getHost() == null
                || !Set.of(
                                "github.com",
                                "objects.githubusercontent.com",
                                "release-assets.githubusercontent.com")
                        .contains(uri.getHost())) {
            throw new IOException("Unzulässige Downloadquelle im Release.");
        }
        return uri;
    }

    private static void validateJar(byte[] bytes, String version, String platform) throws IOException {
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (!entry.getName().equals("plugin.yml")) continue;
                byte[] metadata = zip.readNBytes(64 * 1024 + 1);
                if (metadata.length > 64 * 1024)
                    throw new IOException("Plugin-Metadaten sind zu groß.");
                var options = new org.yaml.snakeyaml.LoaderOptions();
                options.setAllowDuplicateKeys(false);
                Object document =
                        new org.yaml.snakeyaml.Yaml(
                                        new org.yaml.snakeyaml.constructor.SafeConstructor(options))
                                .load(new String(metadata, StandardCharsets.UTF_8));
                if (!(document instanceof java.util.Map<?, ?> values)
                        || !"EasySpawners".equals(values.get("name"))
                        || !version.equals(values.get("version"))
                        || !(platform.equals("paper-1.21") ? "1.21.8" : "26.1").equals(String.valueOf(values.get("api-version")))
                        || !"de.lightrixx.easyspawners.EasySpawnersPlugin"
                                .equals(values.get("main"))) {
                    throw new IOException(
                            "Update-Metadaten passen nicht zu EasySpawners und dem Release-Tag.");
                }
                return;
            }
        }
        throw new IOException("Update enthält keine plugin.yml.");
    }

    private <T> CompletableFuture<T> submit(long expected, java.util.concurrent.Callable<T> job) {
        var future = new CompletableFuture<T>();
        try {
            executor.execute(
                    () -> {
                        try {
                            future.complete(job.call());
                        } catch (Exception failure) {
                            synchronized (this) {
                                if (!closed && generation == expected) status =
                                    new Status(
                                            "Vorgang fehlgeschlagen; siehe Serverlog",
                                            null,
                                            System.currentTimeMillis());
                            }
                            future.completeExceptionally(failure);
                        }
                    });
        } catch (java.util.concurrent.RejectedExecutionException failure) {
            future.completeExceptionally(failure);
        }
        return future;
    }

    private static Transport http() {
        HttpClient client =
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(10))
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .build();
        return (uri, maximum) -> {
            var request =
                    HttpRequest.newBuilder(uri)
                            .timeout(Duration.ofSeconds(15))
                            .header("User-Agent", "EasySpawners-Update")
                            .GET()
                            .build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var body = response.body()) {
                if (response.statusCode() != 200)
                    throw new IOException("GitHub antwortet mit HTTP " + response.statusCode());
                byte[] bytes = body.readNBytes(maximum + 1);
                if (bytes.length > maximum)
                    throw new IOException("Update-Antwort überschreitet die Größenbegrenzung.");
                return bytes;
            }
        };
    }

    @Override
    public synchronized void close() {
        closed = true;
        generation++;
        executor.shutdown();
    }
}
