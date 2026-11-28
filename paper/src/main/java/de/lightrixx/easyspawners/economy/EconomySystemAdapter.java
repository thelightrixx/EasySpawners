package de.lightrixx.easyspawners.economy;

import org.bukkit.Server;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Bindet ausschließlich die öffentliche, idempotente EconomyApi als Bukkit-Service. */
public final class EconomySystemAdapter implements EconomyGateway {
    private final Object api;
    private final Method deposit;
    private final Method format;

    public EconomySystemAdapter(Server server) throws ReflectiveOperationException {
        Plugin economy =
                Objects.requireNonNull(
                        server.getPluginManager().getPlugin("EconomySystem"),
                        "EconomySystem fehlt.");
        Class<?> contract =
                Class.forName(
                        "de.Minefalo.economySystem.api.EconomyApi",
                        false,
                        economy.getClass().getClassLoader());
        api =
                Objects.requireNonNull(
                        server.getServicesManager().load(contract),
                        "EconomySystem hat keine EconomyApi registriert.");
        deposit =
                contract.getMethod(
                        "erstatten",
                        UUID.class,
                        UUID.class,
                        String.class,
                        BigDecimal.class,
                        String.class,
                        String.class);
        format = contract.getMethod("formatiere", BigDecimal.class);
    }

    @Override
    public CompletableFuture<Result> deposit(
            UUID transaction, UUID player, String name, BigDecimal amount, String reason) {
        try {
            Object returned =
                    deposit.invoke(api, transaction, player, name, amount, "EasySpawners", reason);
            if (!(returned instanceof CompletableFuture<?> future)) {
                return CompletableFuture.failedFuture(
                        new IllegalStateException("EconomyApi liefert kein Future."));
            }
            return future.thenApply(
                    value -> {
                        if (!(value instanceof Enum<?> result))
                            throw new IllegalStateException("Unbekanntes API-Ergebnis.");
                        return switch (result.name()) {
                            case "OK" -> Result.OK;
                            case "DUPLIKAT" -> Result.DUPLICATE;
                            case "MAXIMUM",
                                    "NICHT_ERLAUBT",
                                    "UNGUELTIGER_BETRAG",
                                    "FEHLER",
                                    "KEIN_GELD" ->
                                    Result.REJECTED;
                            default ->
                                    throw new IllegalStateException(
                                            "Unbekanntes Buchungsergebnis: " + result.name());
                        };
                    });
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    @Override
    public String format(BigDecimal amount) {
        try {
            return (String) format.invoke(api, amount);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Währungsformatierung fehlgeschlagen.", failure);
        }
    }
}
