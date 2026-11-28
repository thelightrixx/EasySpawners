package de.lightrixx.easyspawners.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

class InstanceIdentityTest {
    @TempDir Path directory;

    @Test
    void restartKeepsIdentityAndConfiguredIdentityDoesNotRewriteFiles() throws Exception {
        UUID identity = InstanceIdentity.load(directory, "");
        assertEquals(identity, InstanceIdentity.load(directory, ""));
        UUID explicit = UUID.randomUUID();
        assertEquals(explicit, InstanceIdentity.load(directory, explicit.toString()));
        assertEquals(identity, InstanceIdentity.load(directory, ""));
    }

    @Test
    void corruptIdentityIsPreservedAndReported() throws Exception {
        Files.writeString(directory.resolve("instance-id.txt"), "invalid");
        assertThrows(IllegalArgumentException.class, () -> InstanceIdentity.load(directory, ""));
        assertEquals("invalid", Files.readString(directory.resolve("instance-id.txt")));
    }

    @Test
    void databaseCredentialsAreRedactedAndJdbcInjectionIsRejected() {
        var db =
                new MysqlKonfiguration(
                        "127.0.0.1",
                        3306,
                        "easyspawners",
                        "user",
                        "private-test-password",
                        false,
                        4);
        assertFalse(db.toString().contains("private-test-password"));
        assertThrows(
                IllegalArgumentException.class,
                () -> new MysqlKonfiguration("localhost/?x=1", 3306, "db", "user", "", false, 4));
        assertThrows(
                IllegalArgumentException.class,
                () -> new MysqlKonfiguration("localhost", 3306, "db?x=1", "user", "", false, 4));
    }
}
