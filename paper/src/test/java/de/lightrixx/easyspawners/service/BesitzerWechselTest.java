package de.lightrixx.easyspawners.service;

import de.lightrixx.easyspawners.EasySpawnersPlugin;
import de.lightrixx.easyspawners.core.*;
import de.lightrixx.easyspawners.economy.EconomyGateway;
import de.lightrixx.easyspawners.model.*;
import de.lightrixx.easyspawners.storage.*;
import de.lightrixx.easyspawners.world.*;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.*;
import org.mockito.*;
import org.slf4j.LoggerFactory;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BesitzerWechselTest {
    private final UUID worldId = UUID.randomUUID(), ownerId = UUID.randomUUID(), recipientId = UUID.randomUUID();
    private final SpawnerState before = new SpawnerState(UUID.randomUUID(), new BlockPosition(worldId, 0, 64, 0), "zombie", 3, ownerId, "Owner", Set.of(UUID.randomUUID()), Map.of("ROTTEN_FLESH", 90L), 0.25, 100, 4);
    private final EasySpawnersPlugin plugin = mock(EasySpawnersPlugin.class);
    private final IoQueue io = mock(IoQueue.class);
    private final MysqlStore store = mock(MysqlStore.class);
    private final SpawnerItems items = mock(SpawnerItems.class);
    private final Player owner = mock(Player.class), recipient = mock(Player.class);
    private final CompletableFuture<Object> write = new CompletableFuture<>();
    private SpawnerManager manager;
    private SpawnerManager.Entry entry;
    private MockedStatic<Bukkit> bukkit;
    @BeforeEach void setup() {
        var world = mock(World.class); var block = mock(Block.class); var spawner = mock(CreatureSpawner.class);
        when(world.getUID()).thenReturn(worldId); when(world.getName()).thenReturn("world"); when(world.isChunkLoaded(0, 0)).thenReturn(true);
        when(world.getBlockAt(0, 64, 0)).thenReturn(block); when(block.getState()).thenReturn(spawner); when(spawner.getBlock()).thenReturn(block); when(items.id(spawner)).thenReturn(before.id());
        bukkit = mockStatic(Bukkit.class); bukkit.when(() -> Bukkit.getWorld(worldId)).thenReturn(world);
        when(owner.getWorld()).thenReturn(world); when(recipient.getWorld()).thenReturn(world);
        when(owner.getUniqueId()).thenReturn(ownerId); when(recipient.getUniqueId()).thenReturn(recipientId); when(recipient.getName()).thenReturn("Recipient");
        when(owner.getY()).thenReturn(64d); when(recipient.getY()).thenReturn(64d); when(recipient.isOnline()).thenReturn(true);
        when(plugin.hasPermission(owner, "easyspawners.use")).thenReturn(true); when(plugin.hasPermission(recipient, "easyspawners.use")).thenReturn(true);
        var config = mock(Settings.class); when(plugin.settings()).thenReturn(config); when(config.enabled("world")).thenReturn(true);
        when(store.healthy()).thenReturn(true); var listener = mock(WorldListener.class); when(plugin.worldListener()).thenReturn(listener); when(listener.canInteract(any(), eq(block))).thenReturn(true);
        doReturn(write).when(io).submit(any()); doAnswer(call -> { ((Runnable) call.getArgument(0)).run(); return null; }).when(plugin).main(any());
        when(plugin.getSLF4JLogger()).thenReturn(LoggerFactory.getLogger(getClass()));
        manager = new SpawnerManager(plugin, io, store, mock(EconomyGateway.class), items, mock(Messages.class), new MysqlStore.Recovery(List.of(), List.of()));
        entry = new SpawnerManager.Entry(before, before);
    }
    @AfterEach void cleanup() { bukkit.close(); }
    @Test void eigentuemerWirdErstNachErfolgreichemSchreibenVeroeffentlicht() throws Exception {
        manager.transferOwner(owner, recipient, entry, before);
        assertTrue(entry.busy); assertEquals(ownerId, entry.state.owner());
        var work = ArgumentCaptor.forClass(Callable.class); verify(io).submit(work.capture()); work.getValue().call();
        verify(store).save(argThat(changes -> changes.size() == 1 && changes.getFirst().before().equals(before) && changes.getFirst().after().owner().equals(recipientId)));
        write.complete(null);
        assertEquals(recipientId, entry.state.owner()); assertEquals(before.stock(), entry.state.stock()); assertEquals(before.credit(), entry.state.credit()); assertTrue(entry.state.trusted().isEmpty()); assertFalse(entry.busy);
    }
    @Test void schreibfehlerBehaeltDenAltenBesitzerUndSperrtWeitereAenderungen() {
        manager.transferOwner(owner, recipient, entry, before); write.completeExceptionally(new IllegalStateException("Schreibfehler"));
        assertEquals(before, entry.state); assertTrue(entry.failed); assertFalse(entry.busy);
    }
    @Test void rechteAbstandUndGeaenderterBesitzerWerdenVorDemAuftragGeprueft() {
        when(plugin.hasPermission(recipient, "easyspawners.use")).thenReturn(false); manager.transferOwner(owner, recipient, entry, before);
        when(plugin.hasPermission(recipient, "easyspawners.use")).thenReturn(true); when(recipient.getX()).thenReturn(100d); manager.transferOwner(owner, recipient, entry, before);
        when(recipient.getX()).thenReturn(0d); entry.state = before.transferTo(recipientId, "Recipient"); manager.transferOwner(owner, recipient, entry, before);
        verifyNoInteractions(io);
    }
}
