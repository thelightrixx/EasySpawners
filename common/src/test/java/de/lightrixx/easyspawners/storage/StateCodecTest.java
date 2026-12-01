package de.lightrixx.easyspawners.storage;

import static org.junit.jupiter.api.Assertions.*;

import de.lightrixx.easyspawners.Fixtures;

import org.junit.jupiter.api.Test;

class StateCodecTest {
    @Test
    void fullSnapshotRoundTripsIncludingOwnerTrustLootAndProgress() {
        var state =
                Fixtures.state(64, 1234)
                        .change(
                                64,
                                java.util.Set.of(Fixtures.MANAGER),
                                java.util.Map.of("ROTTEN_FLESH", 1234L),
                                .75,
                                417)
                        .configure("Höhle West", true);
        assertEquals(state, StateCodec.decode(StateCodec.encode(state)));
        assertNull(StateCodec.decode(StateCodec.encode(null)));
    }

    @Test
    void oldJournalSnapshotsDefaultToUnnamedAndEnabled() {
        var state = Fixtures.state(3, 17);
        var json =
                com.google.gson.JsonParser.parseString(StateCodec.encode(state)).getAsJsonObject();
        var snapshot = json.getAsJsonObject("state");
        snapshot.remove("label");
        snapshot.remove("paused");
        assertEquals(state, StateCodec.decode(json.toString()));
    }

    @Test
    void unknownFormatsAndCorruptStateAreNotSilentlyReset() {
        assertThrows(
                IllegalArgumentException.class,
                () -> StateCodec.decode("{\"format\":999,\"state\":null}"));
        String state = StateCodec.encode(Fixtures.state(1, 4));
        assertThrows(
                RuntimeException.class,
                () -> StateCodec.decode(state.replace("\"count\":1", "\"count\":-1")));
    }

    @Test
    void snapshotsAreImmutable() {
        var state = Fixtures.state(1, 4);
        assertThrows(UnsupportedOperationException.class, () -> state.stock().put("BONE", 4L));
        assertThrows(UnsupportedOperationException.class, () -> state.trusted().clear());
    }
}
