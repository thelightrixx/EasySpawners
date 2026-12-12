package de.lightrixx.easyspawners.gui;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import de.lightrixx.easyspawners.EasySpawnersPlugin;
import de.lightrixx.easyspawners.core.Messages;
import de.lightrixx.easyspawners.core.Settings;
import de.lightrixx.easyspawners.model.BlockPosition;
import de.lightrixx.easyspawners.model.SpawnerDirectory;
import de.lightrixx.easyspawners.model.SpawnerState;
import de.lightrixx.easyspawners.service.SpawnerManager;
import de.lightrixx.easyspawners.storage.MysqlStore;
import de.lightrixx.easyspawners.world.WorldListener;

import net.kyori.adventure.text.Component;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Collectors;

class SpawnerMenusTest {
    private final EasySpawnersPlugin plugin = mock(EasySpawnersPlugin.class);
    private final SpawnerManager manager = mock(SpawnerManager.class);
    private final Player player = mock(Player.class);
    private final InventoryView view = mock(InventoryView.class);
    private final AtomicReference<Inventory> current = new AtomicReference<>(mock(Inventory.class));
    private final AtomicReference<Consumer<MysqlStore.OwnerPage>> response =
            new AtomicReference<>();
    private MockedStatic<Bukkit> bukkit;
    private MockedConstruction<ItemStack> items;
    private SpawnerMenus menus;
    private final AtomicReference<Runnable> scheduled = new AtomicReference<>();

    @BeforeEach
    void setup() throws Exception {
        bukkit = mockStatic(Bukkit.class);
        items =
                mockConstruction(
                        ItemStack.class,
                        (stack, context) -> {
                            when(stack.getMaxStackSize())
                                    .thenReturn(
                                            context.arguments().getFirst() == Material.EGG
                                                    ? 16
                                                    : 64);
                            when(stack.editMeta(any()))
                                    .thenAnswer(
                                            call -> {
                                                Consumer<ItemMeta> edit = call.getArgument(0);
                                                edit.accept(mock(ItemMeta.class));
                                                return true;
                                            });
                        });
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.isOnline()).thenReturn(true);
        when(player.getOpenInventory()).thenReturn(view);
        when(view.getTopInventory()).thenAnswer(call -> current.get());
        when(player.openInventory(any(Inventory.class)))
                .thenAnswer(
                        call -> {
                            current.set(call.getArgument(0));
                            return view;
                        });
        when(plugin.manager()).thenReturn(manager);
        when(plugin.hasPermission(eq(player), anyString())).thenReturn(true);
        var settings = mock(Settings.class);
        var messages = mock(Messages.class);
        when(plugin.settings()).thenReturn(settings);
        when(plugin.messages()).thenReturn(messages);
        when(messages.render(anyString(), anyMap())).thenReturn(Component.empty());
        var gui = new YamlConfiguration();
        try (var reader =
                new InputStreamReader(
                        getClass().getResourceAsStream("/config/gui.yml"),
                        StandardCharsets.UTF_8)) {
            gui.load(reader);
        }
        when(settings.gui()).thenReturn(gui);
        when(settings.types()).thenReturn(Map.of());
        bukkit.when(
                        () ->
                                Bukkit.createInventory(
                                        any(InventoryHolder.class), eq(54), any(Component.class)))
                .thenAnswer(
                        call -> {
                            var inventory = mock(Inventory.class);
                            when(inventory.getHolder()).thenReturn(call.getArgument(0));
                            return inventory;
                        });
        when(manager.directory(eq(player), any(), any()))
                .thenAnswer(
                        call -> {
                            response.set(call.getArgument(2));
                            return true;
                        });
        menus = new SpawnerMenus(plugin);
    }

    @AfterEach
    void cleanup() {
        items.close();
        bukkit.close();
    }

    @Test
    void bookReloadsTheOriginalSearchAfterOpeningATrustedSpawnerAndPaging() {
        var entry = localEntry(false);
        entry.state =
                entry.state.withStock(
                        Arrays.stream(Material.values())
                                .filter(
                                        material ->
                                                material.name().endsWith("_WOOL")
                                                        || material.name().endsWith("_GLASS")
                                                        || material.name().endsWith("_BED"))
                                .limit(37)
                                .collect(Collectors.toMap(Material::name, material -> 1L)));
        var request =
                new SpawnerDirectory(
                        player.getUniqueId(), SpawnerDirectory.Scope.TRUSTED, "Nord", 3);
        menus.openDirectory(player, request.scope(), "Nord", 3);
        response.get().accept(new MysqlStore.OwnerPage(List.of(entry.state), false));
        click(9, ClickType.LEFT).run();
        assertInstanceOf(SpawnerMenus.Session.class, current.get().getHolder());
        click(53, ClickType.LEFT).run();
        assertEquals(1, ((SpawnerMenus.Session) current.get().getHolder()).page);
        click(0, ClickType.LEFT).run();
        verify(manager, times(2)).directory(eq(player), eq(request), any());
        assertTrue(((SpawnerMenus.DirectorySession) current.get().getHolder()).loading);
    }

    @Test
    void directInteractionStartsWithAnUnfilteredOwnerDirectory() {
        menus.open(player, localEntry(true), 0);
        click(0, ClickType.LEFT).run();
        var request =
                new SpawnerDirectory(player.getUniqueId(), SpawnerDirectory.Scope.OWNED, "", 1);
        verify(manager).directory(eq(player), eq(request), any());
    }

    @Test
    void leftClickTakesOneStackOfTheSelectedMaterialAndRechecksProtection() {
        var entry = localEntry(true);
        entry.state = entry.state.withStock(Map.of("ARROW", 5L, "EGG", 50L));
        menus.open(player, entry, 0);
        click(10, ClickType.LEFT).run();
        var after = ArgumentCaptor.forClass(SpawnerState.class);
        var delivery = ArgumentCaptor.forClass(BooleanSupplier.class);
        verify(manager)
                .mutate(
                        eq(player),
                        eq(entry),
                        after.capture(),
                        eq("TAKE"),
                        anyString(),
                        delivery.capture(),
                        any());
        assertEquals(Map.of("ARROW", 5L, "EGG", 34L), after.getValue().stock());
        when(plugin.worldListener().canInteract(eq(player), any())).thenReturn(false);
        assertFalse(delivery.getValue().getAsBoolean());
        verify(player.getInventory(), never()).setStorageContents(any());
    }

    @Test
    void rightClickLeavesOtherLootAndOverflowInStorage() {
        var entry = localEntry(true);
        menus.open(player, entry, 0);
        click(10, ClickType.RIGHT).run();
        var after = ArgumentCaptor.forClass(SpawnerState.class);
        verify(manager)
                .mutate(
                        eq(player),
                        eq(entry),
                        after.capture(),
                        eq("TAKE"),
                        anyString(),
                        any(),
                        any());
        assertEquals(Map.of("ARROW", 5L, "BONE", 22L), after.getValue().stock());
    }

    @Test
    void refreshCannotRedirectAPendingClickToAnotherMaterial() {
        var entry = localEntry(true);
        menus.open(player, entry, 0);
        var pending = click(9, ClickType.LEFT);
        entry.state = entry.state.withStock(Map.of("BONE", 150L));
        bukkit.when(Bukkit::getOnlinePlayers).thenReturn(List.of(player));
        menus.refresh();
        pending.run();
        verify(plugin.messages()).send(player, "loot-unavailable");
        verify(manager, never()).mutate(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void onlyRegularOwnerClicksCanWithdrawLootAndFullInventoriesKeepStock() {
        var entry = localEntry(true);
        menus.open(player, entry, 0);
        assertNull(click(9, ClickType.SHIFT_LEFT));
        assertNull(click(9, ClickType.NUMBER_KEY));
        when(player.getInventory().getStorageContents()).thenReturn(new ItemStack[0]);
        click(9, ClickType.RIGHT).run();
        verify(plugin.messages()).send(player, "inventory-full");
        when(manager.allowed(player, entry, true)).thenReturn(false);
        click(9, ClickType.LEFT).run();
        verify(manager, times(2)).allowed(player, entry, true);
        verify(manager, never()).mutate(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void trustedViewerSeesBothSharesButCannotTakeDisplayedLoot() {
        var entry = localEntry(false);
        when(manager.salePreview(entry.state, player.getUniqueId()))
                .thenReturn(Optional.of(new SpawnerManager.SalePreview("4", "6")));
        menus.open(player, entry, 0);
        verify(plugin.messages(), times(2))
                .render(anyString(), eq(Map.of("seller", "4", "owner", "6")));
        assertNull(click(10, ClickType.LEFT));
        assertNull(click(10, ClickType.RIGHT));
    }

    private Runnable click(int slot, ClickType type) {
        var event = mock(InventoryClickEvent.class);
        when(event.getView()).thenReturn(view);
        when(event.getWhoClicked()).thenReturn(player);
        when(event.getRawSlot()).thenReturn(slot);
        when(event.getClick()).thenReturn(type);
        menus.clicked(event);
        verify(event).setCancelled(true);
        return scheduled.getAndSet(null);
    }

    private SpawnerManager.Entry localEntry(boolean owner) {
        var scheduler = mock(BukkitScheduler.class);
        bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
        when(scheduler.runTask(eq(plugin), any(Runnable.class)))
                .thenAnswer(
                        call -> {
                            scheduled.set(call.getArgument(1));
                            return null;
                        });
        var id = player.getUniqueId();
        bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(player);
        var world = mock(World.class);
        when(world.getUID()).thenReturn(UUID.randomUUID());
        when(player.getWorld()).thenReturn(world);
        when(plugin.settings().enabled(any())).thenReturn(true);
        var inventory = mock(PlayerInventory.class);
        when(player.getInventory()).thenReturn(inventory);
        when(inventory.getStorageContents()).thenReturn(new ItemStack[2]);
        when(inventory.getMaxStackSize()).thenReturn(64);
        var entry = mock(SpawnerManager.Entry.class);
        entry.loaded = true;
        entry.state =
                new SpawnerState(
                                UUID.randomUUID(),
                                new BlockPosition(world.getUID(), 0, 0, 0),
                                "skeleton",
                                1,
                                owner ? id : UUID.randomUUID(),
                                "Owner",
                                owner ? Set.of() : Set.of(id),
                                Map.of("ARROW", 5L, "BONE", 150L),
                                0,
                                100,
                                1)
                        .configure("Nord", false);
        when(manager.entry(entry.state.id())).thenReturn(entry);
        when(manager.allowed(eq(player), eq(entry), anyBoolean())).thenReturn(true);
        var spawner = mock(CreatureSpawner.class);
        var block = mock(Block.class);
        when(spawner.getBlock()).thenReturn(block);
        when(manager.block(any())).thenReturn(spawner);
        var protection = mock(WorldListener.class);
        when(plugin.worldListener()).thenReturn(protection);
        when(protection.canInteract(player, block)).thenReturn(true);
        return entry;
    }

    @Test
    void closingDuringTheReadDoesNotReopenOrRenderTheMenu() {
        menus.openDirectory(player, SpawnerDirectory.Scope.OWNED, "", 1);
        var inventory = current.get();
        current.set(mock(Inventory.class));
        response.get().accept(new MysqlStore.OwnerPage(List.of(), false));
        verify(player, times(1)).openInventory(any(Inventory.class));
        verify(inventory, never()).clear();
    }

    @Test
    void repeatedOpensWhileLoadingCannotQueueMoreReads() {
        menus.openDirectory(player, SpawnerDirectory.Scope.OWNED, "", 1);
        menus.openDirectory(player, SpawnerDirectory.Scope.TRUSTED, "zombie", 1);
        verify(manager, times(1)).directory(eq(player), any(), any());
        response.get().accept(new MysqlStore.OwnerPage(List.of(), false));
        var session = (SpawnerMenus.DirectorySession) current.get().getHolder();
        assertFalse(session.loading);
        assertTrue(session.entries.isEmpty());
    }

    @Test
    void databaseFailureClosesTheWaitingMenu() {
        menus.openDirectory(player, SpawnerDirectory.Scope.OWNED, "", 1);
        response.get().accept(null);
        verify(player).closeInventory();
    }

    @Test
    void shiftClicksAndDragsCannotMoveItemsThroughTheDirectory() {
        menus.openDirectory(player, SpawnerDirectory.Scope.OWNED, "", 1);
        var click = mock(InventoryClickEvent.class);
        when(click.getView()).thenReturn(view);
        when(click.getWhoClicked()).thenReturn(player);
        when(click.getRawSlot()).thenReturn(70);
        menus.clicked(click);
        verify(click).setCancelled(true);
        var drag = mock(InventoryDragEvent.class);
        when(drag.getView()).thenReturn(view);
        menus.dragged(drag);
        verify(drag).setCancelled(true);
        verify(plugin, never()).worldListener();
    }

    @Test
    void remoteDirectoryEntriesRenderWithoutResolvingABlock() {
        menus.openDirectory(player, SpawnerDirectory.Scope.OWNED, "Nord", 2);
        var state =
                new SpawnerState(
                                UUID.randomUUID(),
                                new BlockPosition(UUID.randomUUID(), 1, 64, 1),
                                "zombie",
                                1,
                                player.getUniqueId(),
                                "Owner",
                                Set.of(),
                                Map.of(),
                                0,
                                100,
                                1)
                        .configure("Nord", false);
        response.get().accept(new MysqlStore.OwnerPage(List.of(state), true));
        var session = (SpawnerMenus.DirectorySession) current.get().getHolder();
        assertEquals(Map.of(9, state), session.entries);
        assertTrue(session.more);
        assertFalse(session.loading);
        verify(manager, never()).block(any());
    }
}
