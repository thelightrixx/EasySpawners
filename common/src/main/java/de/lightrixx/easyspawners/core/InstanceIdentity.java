package de.lightrixx.easyspawners.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

public final class InstanceIdentity {
    private InstanceIdentity() {}

    public static UUID load(Path directory, String configured) throws IOException {
        if (!configured.isBlank()) return UUID.fromString(configured);
        Path file = directory.resolve("instance-id.txt");
        if (!Files.exists(file)) {
            try {
                Files.writeString(
                        file,
                        UUID.randomUUID() + "\n",
                        StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE_NEW);
            } catch (FileAlreadyExistsException concurrentStart) {
                /* Der andere Start hat die Kennung bereits angelegt. */
            }
        }
        return UUID.fromString(Files.readString(file, StandardCharsets.UTF_8).strip());
    }
}
