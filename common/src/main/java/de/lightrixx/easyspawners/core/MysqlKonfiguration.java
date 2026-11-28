package de.lightrixx.easyspawners.core;

import java.util.Objects;

public record MysqlKonfiguration(
        String host,
        int port,
        String database,
        String username,
        String password,
        boolean ssl,
        int poolSize) {
    public MysqlKonfiguration {
        Objects.requireNonNull(host, "MySQL-Host fehlt.");
        Objects.requireNonNull(database, "MySQL-Datenbank fehlt.");
        Objects.requireNonNull(username, "MySQL-Benutzer fehlt.");
        Objects.requireNonNull(password, "MySQL-Passwort darf nicht null sein.");
        if (!host.matches("[a-zA-Z0-9_.:-]{1,253}")
                || !database.matches("[a-zA-Z0-9_]{1,64}")
                || username.isBlank()
                || username.length() > 128
                || port < 1
                || port > 65535
                || poolSize < 1
                || poolSize > 20) {
            throw new IllegalArgumentException("Ungültige MySQL-Konfiguration.");
        }
    }

    public String jdbcUrl() {
        String address = host.contains(":") ? "[" + host + "]" : host;
        return "jdbc:mysql://"
                + address
                + ":"
                + port
                + "/"
                + database
                + "?sslMode="
                + (ssl ? "REQUIRED" : "DISABLED")
                + "&allowPublicKeyRetrieval="
                + !ssl
                + "&serverTimezone=UTC&characterEncoding=UTF-8&connectTimeout=10000&socketTimeout=10000";
    }

    @Override
    public String toString() {
        return "MysqlKonfiguration[host=" + host + ", database=" + database + ", password=***]";
    }
}
