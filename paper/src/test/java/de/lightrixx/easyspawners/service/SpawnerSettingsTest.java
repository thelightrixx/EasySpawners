package de.lightrixx.easyspawners.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import de.lightrixx.easyspawners.EasySpawnersPlugin;
import de.lightrixx.easyspawners.core.Messages;
import de.lightrixx.easyspawners.core.Settings;
import de.lightrixx.easyspawners.economy.EconomyGateway;
import de.lightrixx.easyspawners.model.BlockPosition;
import de.lightrixx.easyspawners.model.SpawnerDirectory;
import de.lightrixx.easyspawners.model.SpawnerState;
import de.lightrixx.easyspawners.storage.IoQueue;
import de.lightrixx.easyspawners.storage.MysqlStore;
import de.lightrixx.easyspawners.world.SpawnerItems;
import de.lightrixx.easyspawners.world.WorldListener;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

class SpawnerSettingsTest {
    private final UUID worldId = UUID.randomUUID(), ownerId = UUID.randomUUID();
    private final SpawnerState before =
            new SpawnerState(
                    UUID.randomUUID(),
                    new BlockPosition(worldId, 0, 64, 0),
                    "zombie",
                    2,
                    ownerId,
                    "Owner",
                    Set.of(UUID.randomUUID()),
                    Map.of("ROTTEN_FLESH", 17L),
                    .5,
                    120,
                    4);
    private final EasySpawnersPlugin plugin = mock(EasySpawnersPlugin.class);
    private final IoQueue io = mock(IoQueue.class);
    private final MysqlStore store = mock(MysqlStore.class);
    private final EconomyGateway economy = mock(EconomyGateway.class);
    private final SpawnerItems items = mock(SpawnerItems.class);
    private final Settings settings = mock(Settings.class);
    private final Messages messages = mock(Messages.class);
    private final WorldListener protection = mock(WorldListener.class);
    private final Player player = mock(Player.class);
    private final Block block = mock(Block.class);
    private final CompletableFuture<Object> write = new CompletableFuture<>();
    private SpawnerManager manager;
    private SpawnerManager.Entry entry;
    private MockedStatic<Bukkit> bukkit;

    @BeforeEach
    void setup() {
        var world = mock(World.class);
        var spawner = mock(CreatureSpawner.class);
        when(world.getUID()).thenReturn(worldId);
        when(world.getName()).thenReturn("world");
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        when(world.getBlockAt(0, 64, 0)).thenReturn(block);
        when(block.getState()).thenReturn(spawner);
        when(spawner.getBlock()).thenReturn(block);
        when(items.id(spawner)).thenReturn(before.id());
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(() -> Bukkit.getWorld(worldId)).thenReturn(world);
        when(player.getWorld()).thenReturn(world);
        when(player.getY()).thenReturn(64d);
        when(player.getUniqueId()).thenReturn(ownerId);
        when(player.isOnline()).thenReturn(true);
        when(plugin.hasPermission(eq(player), anyString())).thenReturn(true);
        when(plugin.settings()).thenReturn(settings);
        when(plugin.messages()).thenReturn(messages);
        when(settings.enabled("world")).thenReturn(true);
        when(settings.messages()).thenReturn(new YamlConfiguration());
        when(store.healthy()).thenReturn(true);
        when(plugin.worldListener()).thenReturn(protection);
        when(protection.canInteract(player, block)).thenReturn(true);
        doReturn(write).when(io).submit(any());
        doAnswer(
                        call -> {
                            ((Runnable) call.getArgument(0)).run();
                            return null;
                        })
                .when(plugin)
                .main(any());
        manager =
                new SpawnerManager(
                        plugin,
                        io,
                        store,
                        economy,
                        items,
                        messages,
                        new MysqlStore.Recovery(List.of(), List.of()));
        entry = new SpawnerManager.Entry(before, before);
    }

    @AfterEach
    void cleanup() {
        bukkit.close();
    }

    @Test
    void previewShowsOnlyApplicableAmountsWithoutStartingAnyPayments() {
        var type =
                new de.lightrixx.easyspawners.model.SpawnerType(
                        "zombie",
                        "ZOMBIE",
                        "Zombie",
                        BigDecimal.ONE,
                        List.of(
                                new de.lightrixx.easyspawners.model.SpawnerType.Loot(
                                        "ROTTEN_FLESH", new BigDecimal("0.015"), 1)));
        when(settings.types()).thenReturn(Map.of("zombie", type));
        when(settings.decimals()).thenReturn(2);
        when(settings.managerPercent()).thenReturn(33);
        when(economy.format(any())).thenAnswer(call -> call.getArgument(0) + " Coins");
        var trusted = before.trusted().iterator().next();
        assertEquals(
                new SpawnerManager.SalePreview("0.25 Coins", "0.25 Coins"),
                manager.salePreview(before, ownerId).orElseThrow());
        assertEquals(
                new SpawnerManager.SalePreview("0.08 Coins", "0.17 Coins"),
                manager.salePreview(before, trusted).orElseThrow());
        assertTrue(manager.salePreview(before, UUID.randomUUID()).isEmpty());
        assertTrue(manager.salePreview(before.withStock(Map.of()), ownerId).isEmpty());
        assertTrue(manager.salePreview(before.withStock(Map.of("BONE", 1L)), ownerId).isEmpty());
        verify(economy, never()).deposit(any(), any(), any(), any(), any());
        verifyNoInteractions(io);
    }

    @Test
    void changesBecomeVisibleOnlyAfterTheDatabaseAcknowledgesThem() throws Exception {
        manager.configure(player, entry, "Farm Nord", true);
        assertTrue(entry.busy);
        assertSame(before, entry.state);
        var task = ArgumentCaptor.forClass(Callable.class);
        verify(io).submit(task.capture());
        task.getValue().call();
        verify(store)
                .save(
                        argThat(
                                changes ->
                                        changes.size() == 1
                                                && changes.getFirst().before().equals(before)
                                                && changes.getFirst().after().paused()
                                                && changes.getFirst()
                                                        .after()
                                                        .label()
                                                        .equals("Farm Nord")));
        write.complete(null);
        assertFalse(entry.busy);
        assertTrue(entry.state.paused());
        assertEquals("Farm Nord", entry.state.label());
        assertEquals(before.stock(), entry.state.stock());
        assertEquals(before.credit(), entry.state.credit());
        assertEquals(before.remainingTicks(), entry.state.remainingTicks());
        assertEquals(before.trusted(), entry.state.trusted());
        assertSame(entry.state, entry.persisted);
    }

    @Test
    void failedWritesKeepOldSettingsAndLockTheSpawner() {
        manager.configure(player, entry, "Farm Nord", true);
        write.completeExceptionally(new IllegalStateException("Schreibfehler"));
        assertSame(before, entry.state);
        assertTrue(entry.failed);
        assertFalse(entry.busy);
        verify(plugin).failure(contains(before.id().toString()), any());
    }

    @Test
    void ownershipPermissionDistanceAndRegionProtectionAreRequired() {
        when(player.getUniqueId()).thenReturn(before.trusted().iterator().next());
        manager.configure(player, entry, "Farm", true);
        when(player.getUniqueId()).thenReturn(ownerId);
        when(plugin.hasPermission(player, "easyspawners.configure")).thenReturn(false);
        manager.configure(player, entry, "Farm", true);
        when(plugin.hasPermission(player, "easyspawners.configure")).thenReturn(true);
        when(player.getX()).thenReturn(100d);
        manager.configure(player, entry, "Farm", true);
        when(player.getX()).thenReturn(0d);
        when(protection.canInteract(player, block)).thenReturn(false);
        manager.configure(player, entry, "Farm", true);
        verifyNoInteractions(io);
    }

    @Test
    void unchangedSettingsDoNotCreateWrites() {
        manager.configure(player, entry, "", false);
        verifyNoInteractions(io);
        verify(messages).send(player, "settings-unchanged");
    }

    @Test
    void fullAndPausedSpawnersAreExcludedFromActiveProductionStatistics() {
        var type =
                new de.lightrixx.easyspawners.model.SpawnerType(
                        "zombie",
                        "ZOMBIE",
                        "Zombie",
                        new BigDecimal("9.00"),
                        List.of(
                                new de.lightrixx.easyspawners.model.SpawnerType.Loot(
                                        "ROTTEN_FLESH", new BigDecimal("0.15"), 1)));
        when(settings.types()).thenReturn(Map.of("zombie", type));
        when(settings.storageHours()).thenReturn(8d);
        when(settings.radius()).thenReturn(16d);
        when(settings.minCycle()).thenReturn(200);
        when(settings.maxCycle()).thenReturn(800);
        when(settings.checkpointSeconds()).thenReturn(60);
        when(settings.retrySeconds()).thenReturn(30);
        var location = new Location(player.getWorld(), .5, 64.5, .5);
        when(player.getLocation()).thenReturn(location);
        bukkit.when(Bukkit::getOnlinePlayers).thenReturn(List.of(player));
        doReturn(CompletableFuture.completedFuture(null)).when(io).submit(any());
        manager.placed(before.withStock(Map.of("ROTTEN_FLESH", 960L)));
        var loaded = manager.entry(before.id());
        for (int i = 0; i < 20; i++) manager.tick();
        assertEquals(0, manager.stats().get("active"));
        assertEquals(SpawnerManager.ProductionStatus.FULL, manager.productionStatus(loaded.state));
        loaded.state = loaded.state.withStock(before.stock());
        for (int i = 0; i < 20; i++) manager.tick();
        assertEquals(1, manager.stats().get("active"));
        assertEquals(
                SpawnerManager.ProductionStatus.ACTIVE, manager.productionStatus(loaded.state));
        var paused = loaded.state.configure("Farm", true);
        loaded.state = paused;
        for (int i = 0; i < 20; i++) manager.tick();
        assertSame(paused, loaded.state);
        assertEquals(0, manager.stats().get("active"));
        assertEquals(
                SpawnerManager.ProductionStatus.PAUSED, manager.productionStatus(loaded.state));
    }

    @Test
    void directoryLimitsConcurrentReadsAndFiltersAccessAgain() {
        var future = new CompletableFuture<MysqlStore.OwnerPage>();
        doReturn(future).when(io).submit(any());
        var request = new SpawnerDirectory(ownerId, SpawnerDirectory.Scope.OWNED, "", 1);
        var result = new AtomicReference<MysqlStore.OwnerPage>();
        assertTrue(manager.directory(player, request, result::set));
        assertFalse(manager.directory(player, request, result::set));
        var foreign = before.transferTo(UUID.randomUUID(), "Other");
        future.complete(new MysqlStore.OwnerPage(List.of(before, foreign), false));
        assertEquals(List.of(before), result.get().entries());
        verify(io, times(1)).submit(any());
        bukkit.verify(() -> Bukkit.getWorld(any(UUID.class)), never());
    }

    @Test
    void directoryDiscardsResponsesAfterPermissionRevocation() {
        var future = new CompletableFuture<MysqlStore.OwnerPage>();
        doReturn(future).when(io).submit(any());
        var result = new AtomicReference<MysqlStore.OwnerPage>();
        manager.directory(
                player,
                new SpawnerDirectory(ownerId, SpawnerDirectory.Scope.OWNED, "", 1),
                result::set);
        when(plugin.hasPermission(player, "easyspawners.menu")).thenReturn(false);
        future.complete(new MysqlStore.OwnerPage(List.of(before), false));
        assertNull(result.get());
    }
}
