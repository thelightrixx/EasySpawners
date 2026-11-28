package de.lightrixx.easyspawners.util;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

public record PluginVersion(int major, int minor, int patch, String kanal, int stufe, String build)
        implements Comparable<PluginVersion> {
    private static final Pattern MUSTER =
            Pattern.compile(
                    "^[vV]?(\\d+)\\.(\\d+)(?:\\.(\\d+))?(?:-(alpha|beta|preview|rc)(?:\\.(\\d+))?)?(?:\\+(\\d{6}-\\d{4}))?$",
                    Pattern.CASE_INSENSITIVE);

    public PluginVersion {
        if (major < 0 || minor < 0 || patch < 0 || stufe < 0)
            throw new IllegalArgumentException("Negative Versionsnummer.");
        kanal = kanal.toLowerCase(Locale.ROOT);
        if (!java.util.Set.of("", "alpha", "beta", "preview", "rc").contains(kanal))
            throw new IllegalArgumentException("Unbekannter Kanal.");
        if (!build.isEmpty()) datum(build);
    }

    public static PluginVersion parse(String value) {
        if (value == null) throw new IllegalArgumentException("Version fehlt.");
        var match = MUSTER.matcher(value.strip());
        if (!match.matches()) throw new IllegalArgumentException("Ungültige Version: " + value);
        return new PluginVersion(
                Integer.parseInt(match.group(1)),
                Integer.parseInt(match.group(2)),
                match.group(3) == null ? 0 : Integer.parseInt(match.group(3)),
                match.group(4) == null ? "" : match.group(4),
                match.group(5) == null ? 0 : Integer.parseInt(match.group(5)),
                match.group(6) == null ? "" : match.group(6));
    }

    public static Optional<PluginVersion> tryParse(String value) {
        try {
            return Optional.of(parse(value));
        } catch (IllegalArgumentException failure) {
            return Optional.empty();
        }
    }

    public String voll() {
        return "v"
                + major
                + "."
                + minor
                + "."
                + patch
                + (kanal.isEmpty() ? "" : "-" + kanal + (stufe == 0 ? "" : "." + stufe))
                + (build.isEmpty() ? "" : "+" + build);
    }

    public boolean vorabversion() {
        return !kanal.isEmpty();
    }

    private int rang() {
        return switch (kanal) {
            case "alpha" -> 0;
            case "beta" -> 1;
            case "preview" -> 2;
            case "rc" -> 3;
            default -> 4;
        };
    }

    private static LocalDateTime datum(String value) {
        try {
            return LocalDateTime.of(
                    2000 + Integer.parseInt(value.substring(4, 6)),
                    Integer.parseInt(value.substring(2, 4)),
                    Integer.parseInt(value.substring(0, 2)),
                    Integer.parseInt(value.substring(7, 9)),
                    Integer.parseInt(value.substring(9, 11)));
        } catch (RuntimeException failure) {
            throw new IllegalArgumentException("Ungültige Buildnummer: " + value, failure);
        }
    }

    @Override
    public int compareTo(PluginVersion other) {
        int result = Integer.compare(major, other.major);
        if (result == 0) result = Integer.compare(minor, other.minor);
        if (result == 0) result = Integer.compare(patch, other.patch);
        if (result == 0) result = Integer.compare(rang(), other.rang());
        if (result == 0) result = Integer.compare(stufe, other.stufe);
        if (result == 0 && !build.equals(other.build)) {
            if (build.isEmpty()) return 1;
            if (other.build.isEmpty()) return -1;
            result = datum(build).compareTo(datum(other.build));
        }
        return result;
    }
}
