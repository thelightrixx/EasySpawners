package de.lightrixx.easyspawners.storage;

import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

public final class DateiSicherung {
    private DateiSicherung() {}

    public static boolean schreiben(Path ziel, String vorher, String nachher) throws IOException {
        if (nachher.equals(vorher)) {
            return false;
        }
        Files.createDirectories(ziel.toAbsolutePath().getParent());
        if (vorher != null
                && (!Files.isRegularFile(ziel)
                        || !Files.readString(ziel, StandardCharsets.UTF_8).equals(vorher))) {
            throw new IOException(
                    "Datei wurde während der Prüfung geändert: " + ziel.getFileName());
        }
        if (vorher == null && Files.exists(ziel)) {
            throw new IOException("Datei wurde inzwischen angelegt: " + ziel.getFileName());
        }
        Path temporaer =
                Files.createTempFile(
                        ziel.toAbsolutePath().getParent(), ziel.getFileName() + ".", ".tmp");
        try {
            Files.writeString(temporaer, nachher, StandardCharsets.UTF_8);
            try (var kanal = FileChannel.open(temporaer, StandardOpenOption.WRITE)) {
                kanal.force(true);
            }
            if (vorher != null) {
                Files.copy(
                        ziel,
                        ziel.resolveSibling(ziel.getFileName() + ".vor-config-update.bak"),
                        StandardCopyOption.REPLACE_EXISTING);
            }
            try {
                Files.move(
                        temporaer,
                        ziel,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException failure) {
                LoggerFactory.getLogger(DateiSicherung.class)
                        .warn("Atomarer Dateiersatz für {} nicht unterstützt.", ziel.getFileName());
                Files.move(temporaer, ziel, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } finally {
            Files.deleteIfExists(temporaer);
        }
    }

    public static void bootSnapshot(Path ordner) throws IOException {
        if (!Files.isDirectory(ordner)) {
            return;
        }
        try (var dateien = Files.list(ordner)) {
            for (Path datei :
                    dateien.filter(p -> p.getFileName().toString().endsWith(".yml")).toList()) {
                Path neu = datei.resolveSibling(datei.getFileName() + ".pre-boot.bak.1");
                Path alt = datei.resolveSibling(datei.getFileName() + ".pre-boot.bak.2");
                if (Files.exists(neu)) {
                    Files.copy(neu, alt, StandardCopyOption.REPLACE_EXISTING);
                }
                Files.copy(datei, neu, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }
}
