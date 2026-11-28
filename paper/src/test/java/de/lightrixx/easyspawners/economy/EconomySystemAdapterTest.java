package de.lightrixx.easyspawners.economy;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import de.Minefalo.economySystem.api.EconomyApi;

import org.bukkit.Server;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.ServicesManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

class EconomySystemAdapterTest {
    Server server;
    PluginManager plugins;
    ServicesManager services;
    EconomyApi api;
    UUID transaction = UUID.randomUUID(), player = UUID.randomUUID();
    BigDecimal amount = new BigDecimal("5.40");

    @BeforeEach
    void setup() {
        server = mock(Server.class);
        plugins = mock(PluginManager.class);
        services = mock(ServicesManager.class);
        api = mock(EconomyApi.class);
        when(server.getPluginManager()).thenReturn(plugins);
        when(server.getServicesManager()).thenReturn(services);
        when(plugins.getPlugin("EconomySystem")).thenReturn(mock(Plugin.class));
        when(services.load(EconomyApi.class)).thenReturn(api);
    }

    void returns(CompletableFuture<EconomyApi.Result> future) {
        when(api.erstatten(
                        eq(transaction),
                        eq(player),
                        eq("Player"),
                        eq(amount),
                        eq("EasySpawners"),
                        eq("Sale")))
                .thenReturn(future);
    }

    @Test
    void publicServiceReceivesExactTransactionAndFormatting() throws Exception {
        returns(CompletableFuture.completedFuture(EconomyApi.Result.OK));
        when(api.formatiere(amount)).thenReturn("5,40 $");
        var adapter = new EconomySystemAdapter(server);
        assertEquals(
                EconomyGateway.Result.OK,
                adapter.deposit(transaction, player, "Player", amount, "Sale").join());
        assertEquals("5,40 $", adapter.format(amount));
        verify(api).erstatten(transaction, player, "Player", amount, "EasySpawners", "Sale");
        verify(services).load(EconomyApi.class);
    }

    @Test
    void incompleteProviderFutureDoesNotBlockAndDuplicateIsSuccess() throws Exception {
        var completion = new CompletableFuture<EconomyApi.Result>();
        returns(completion);
        var result =
                new EconomySystemAdapter(server)
                        .deposit(transaction, player, "Player", amount, "Sale");
        assertFalse(result.isDone());
        completion.complete(EconomyApi.Result.DUPLIKAT);
        assertEquals(EconomyGateway.Result.DUPLICATE, result.join());
    }

    @Test
    void explicitRejectionsAreRecognized() throws Exception {
        var adapter = new EconomySystemAdapter(server);
        for (var outcome :
                new EconomyApi.Result[] {
                    EconomyApi.Result.MAXIMUM,
                    EconomyApi.Result.NICHT_ERLAUBT,
                    EconomyApi.Result.UNGUELTIGER_BETRAG,
                    EconomyApi.Result.FEHLER,
                    EconomyApi.Result.KEIN_GELD
                }) {
            returns(CompletableFuture.completedFuture(outcome));
            assertEquals(
                    EconomyGateway.Result.REJECTED,
                    adapter.deposit(transaction, player, "Player", amount, "Sale").join());
        }
    }

    @Test
    void unknownResultsAndProviderFailuresStayUnknownRatherThanRefundable() throws Exception {
        var adapter = new EconomySystemAdapter(server);
        returns(CompletableFuture.completedFuture(EconomyApi.Result.UNKNOWN));
        assertThrows(
                java.util.concurrent.CompletionException.class,
                () -> adapter.deposit(transaction, player, "Player", amount, "Sale").join());
        returns(CompletableFuture.failedFuture(new IllegalStateException("Result lost")));
        assertThrows(
                java.util.concurrent.CompletionException.class,
                () -> adapter.deposit(transaction, player, "Player", amount, "Sale").join());
    }

    @Test
    void missingPluginOrServiceFailsStartupClearly() {
        when(plugins.getPlugin("EconomySystem")).thenReturn(null);
        assertThrows(NullPointerException.class, () -> new EconomySystemAdapter(server));
        when(plugins.getPlugin("EconomySystem")).thenReturn(mock(Plugin.class));
        when(services.load(EconomyApi.class)).thenReturn(null);
        assertThrows(NullPointerException.class, () -> new EconomySystemAdapter(server));
    }
}
