package de.lightrixx.easyspawners.economy;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public interface EconomyGateway {
    enum Result {
        OK,
        DUPLICATE,
        REJECTED
    }

    CompletableFuture<Result> deposit(
            UUID transaction, UUID player, String name, BigDecimal amount, String reason);

    String format(BigDecimal amount);
}
