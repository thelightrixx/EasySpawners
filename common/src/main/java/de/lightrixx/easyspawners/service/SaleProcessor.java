package de.lightrixx.easyspawners.service;

import de.lightrixx.easyspawners.economy.EconomyGateway;
import de.lightrixx.easyspawners.model.Sale;
import de.lightrixx.easyspawners.storage.IoQueue;
import de.lightrixx.easyspawners.storage.MysqlStore;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

public final class SaleProcessor {
    public enum Status {
        DONE,
        RESTORED,
        PENDING
    }

    public record Outcome(Status status, Sale sale) {}

    private final IoQueue io;
    private final MysqlStore store;
    private final EconomyGateway economy;
    private final Set<UUID> running = ConcurrentHashMap.newKeySet();
    private final BiConsumer<Outcome, Throwable> completed;

    public SaleProcessor(
            IoQueue io,
            MysqlStore store,
            EconomyGateway economy,
            BiConsumer<Outcome, Throwable> completed) {
        this.io = io;
        this.store = store;
        this.economy = economy;
        this.completed = completed;
    }

    public void start(UUID id) {
        if (running.size() >= 4 || !running.add(id)) return;
        process(id)
                .whenComplete(
                        (outcome, failure) -> {
                            running.remove(id);
                            completed.accept(outcome, failure);
                        });
    }

    private CompletableFuture<Outcome> process(UUID id) {
        return io.submit(() -> store.sale(id))
                .thenCompose(
                        sale -> {
                            if (sale == null)
                                return CompletableFuture.failedFuture(
                                        new IllegalStateException("Verkaufsauftrag fehlt: " + id));
                            if (!sale.status().equals("PENDING"))
                                return CompletableFuture.completedFuture(
                                        new Outcome(
                                                sale.status().equals("DONE")
                                                        ? Status.DONE
                                                        : Status.RESTORED,
                                                sale));
                            if (sale.allPaid())
                                return io.submit(
                                        () -> {
                                            store.finishSale(id);
                                            return new Outcome(Status.DONE, sale);
                                        });
                            Sale.Payment payment =
                                    sale.payments().stream()
                                            .filter(p -> !p.paid())
                                            .findFirst()
                                            .orElseThrow();
                            return economy.deposit(
                                            payment.transactionId(),
                                            payment.recipient(),
                                            payment.name(),
                                            payment.amount(),
                                            "Spawner-Verkauf " + id)
                                    .thenCompose(
                                            result -> {
                                                if (result == EconomyGateway.Result.REJECTED) {
                                                    if (sale.anyPaid())
                                                        return CompletableFuture.completedFuture(
                                                                new Outcome(Status.PENDING, sale));
                                                    return io.submit(
                                                            () -> {
                                                                store.restoreSale(id);
                                                                return new Outcome(
                                                                        Status.RESTORED, sale);
                                                            });
                                                }
                                                return io.submit(
                                                                () -> {
                                                                    store.paid(
                                                                            id,
                                                                            payment
                                                                                    .transactionId());
                                                                    return null;
                                                                })
                                                        .thenCompose(unused -> process(id));
                                            });
                        });
    }
}
