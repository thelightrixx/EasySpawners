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

import net.kyori.adventure.text.Component;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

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

    @BeforeEach
    void setup() throws Exception {
        bukkit = mockStatic(Bukkit.class);
        items = mockConstruction(ItemStack.class);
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
