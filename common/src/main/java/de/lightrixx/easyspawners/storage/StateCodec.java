package de.lightrixx.easyspawners.storage;

import com.google.gson.Gson;

import de.lightrixx.easyspawners.model.SpawnerState;

public final class StateCodec {
    private static final Gson GSON = new Gson();

    private record Envelope(int format, SpawnerState state) {}

    private StateCodec() {}

    public static String encode(SpawnerState state) {
        return state == null ? null : GSON.toJson(new Envelope(1, state));
    }

    public static SpawnerState decode(String text) {
        if (text == null) return null;
        if (text.length() > 1_000_000) throw new IllegalArgumentException("Snapshot zu groß.");
        Envelope envelope = GSON.fromJson(text, Envelope.class);
        if (envelope == null || envelope.format() != 1 || envelope.state() == null) {
            throw new IllegalArgumentException("Unbekanntes Snapshotformat.");
        }
        return envelope.state();
    }
}
