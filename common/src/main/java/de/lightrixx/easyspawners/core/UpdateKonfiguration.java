package de.lightrixx.easyspawners.core;

import java.util.Set;

public record UpdateKonfiguration(
        String repository,
        String channel,
        boolean checkOnStart,
        int intervalMinutes,
        boolean confirmation) {
    public UpdateKonfiguration {
        if (repository == null
                || (!repository.isEmpty()
                        && !repository.matches(
                                "[A-Za-z0-9][A-Za-z0-9_.-]{0,99}/[A-Za-z0-9][A-Za-z0-9_.-]{0,99}"))
                || !Set.of("Release", "Alpha", "Beta", "Preview", "RC").contains(channel)
                || intervalMinutes < 0
                || intervalMinutes > 10080) {
            throw new IllegalArgumentException("Ungültige Update-Konfiguration.");
        }
    }
}
