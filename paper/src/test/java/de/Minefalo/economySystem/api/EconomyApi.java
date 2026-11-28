package de.Minefalo.economySystem.api;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Testvertrag, kein mitgelieferter EconomySystem-Code. */
public interface EconomyApi {
    enum Result {
        OK,
        DUPLIKAT,
        MAXIMUM,
        NICHT_ERLAUBT,
        UNGUELTIGER_BETRAG,
        FEHLER,
        KEIN_GELD,
        UNKNOWN
    }

    CompletableFuture<Result> erstatten(
            UUID transaction,
            UUID player,
            String name,
            BigDecimal amount,
            String source,
            String reason);

    String formatiere(BigDecimal amount);
}
