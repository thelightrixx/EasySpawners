package de.lightrixx.easyspawners.gui;

import de.lightrixx.easyspawners.EasySpawnersPlugin;
import de.lightrixx.easyspawners.model.SpawnerState;
import de.lightrixx.easyspawners.service.SpawnerManager;
import de.lightrixx.easyspawners.world.InventoryDelivery;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class SpawnerMenus implements Listener {
    public static final class Session implements InventoryHolder {
        final UUID player, spawner;
        final int page;
        final Map<Integer, String> buttons = new HashMap<>();
        Inventory inventory;

        Session(UUID player, UUID spawner, int page) {
            this.player = player;
            this.spawner = spawner;
            this.page = page;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    private final EasySpawnersPlugin plugin;

    public SpawnerMenus(EasySpawnersPlugin plugin) {
        this.plugin = plugin;
    }

    public void open(Player player, SpawnerManager.Entry entry, int requestedPage) {
        if (!plugin.manager().allowed(player, entry, false)) return;
        var state = entry.state;
        var type = plugin.settings().types().get(state.type());
        int pages = Math.max(1, (state.stock().size() + 35) / 36),
                page = Math.max(0, Math.min(requestedPage, pages - 1));
        Session session = new Session(player.getUniqueId(), state.id(), page);
        session.inventory =
                Bukkit.createInventory(
                        session,
                        54,
                        plugin.messages()
                                .render(
                                        plugin.settings().gui().getString("title", "Spawner"),
                                        Map.of(
                                                "type",
                                                type == null ? state.type() : type.name(),
                                                "page",
                                                page + 1,
                                                "pages",
                                                pages)));
        render(session, entry);
        player.openInventory(session.inventory);
    }

    private void render(Session session, SpawnerManager.Entry entry) {
        var state = entry.state;
        var info = new ItemStack(Material.SPAWNER);
        info.editMeta(
                meta -> {
                    meta.displayName(
                            Component.text(
                                    state.type() + " × " + state.count(), NamedTextColor.GOLD));
                    meta.lore(
                            List.of(
                                    Component.text(
                                            "Besitzer: "
                                                    + (state.owner() == null
                                                            ? "Naturspawner"
                                                            : state.ownerName()),
                                            NamedTextColor.GRAY),
                                    Component.text(
                                            "Gespeichert: "
                                                    + state.total()
                                                    + " · Wert: "
                                                    + plugin.manager().value(entry),
                                            NamedTextColor.GRAY),
                                    Component.text(
                                            entry.busy
                                                            || entry.failed
                                                            || plugin.manager().locked(state.id())
                                                    ? "Vorgang offen / gesperrt"
                                                    : state.owner() == null
                                                            ? "Produktion erst nach Platzierung"
                                                            : "Produktion bei Spielern in Reichweite",
                                            NamedTextColor.YELLOW),
                                    Component.text(
                                            "Mitverwalter-Verkauf: "
                                                    + plugin.settings().managerPercent()
                                                    + "% Provision",
                                            NamedTextColor.GRAY)));
                });
        session.inventory.setItem(4, info);
        for (int slot = 9; slot < 45; slot++) session.inventory.setItem(slot, null);
        var loot =
                state.stock().entrySet().stream()
                        .sorted(Map.Entry.comparingByKey())
                        .skip((long) session.page * 36)
                        .limit(36)
                        .toList();
        int slot = 9;
        for (var item : loot) {
            Material material = Material.matchMaterial(item.getKey());
            if (material == null) continue;
            ItemStack display =
                    new ItemStack(
                            material, (int) Math.min(item.getValue(), material.getMaxStackSize()));
            display.editMeta(
                    meta ->
                            meta.lore(
                                    List.of(
                                            Component.text(
                                                    "Gesamt: " + item.getValue(),
                                                    NamedTextColor.GOLD),
                                            Component.text(
                                                    "Anzeige des virtuellen Bestands",
                                                    NamedTextColor.GRAY))));
            session.inventory.setItem(slot++, display);
        }
        session.buttons.clear();
        for (String action : new String[] {"previous", "next", "sell", "take", "drop", "close"}) {
            String path = "buttons." + action;
            int buttonSlot = plugin.settings().gui().getInt(path + ".slot");
            ItemStack button =
                    new ItemStack(
                            java.util.Objects.requireNonNull(
                                    Material.matchMaterial(
                                            plugin.settings()
                                                    .gui()
                                                    .getString(path + ".material"))));
            button.editMeta(
                    meta ->
                            meta.displayName(
                                    plugin.messages()
                                            .render(
                                                    plugin.settings()
                                                            .gui()
                                                            .getString(path + ".name"),
                                                    Map.of())));
            session.inventory.setItem(buttonSlot, button);
            session.buttons.put(buttonSlot, action);
        }
    }

    @EventHandler
    public void clicked(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Session session)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)
                || !session.player.equals(player.getUniqueId())
                || event.getRawSlot() < 0
                || event.getRawSlot() >= 54) return;
        String action = session.buttons.get(event.getRawSlot());
        if (action == null) return;
        // Inventarwechsel und Übergaben nach dem Click-Event ausführen.
        Bukkit.getScheduler()
                .runTask(
                        plugin,
                        () -> {
                            if (!player.isOnline()
                                    || player.getOpenInventory().getTopInventory().getHolder()
                                            != session
                                    || plugin.manager() == null) return;
                            if (action.equals("close")) {
                                player.closeInventory();
                                return;
                            }
                            var entry = plugin.manager().entry(session.spawner);
                            if (!plugin.manager()
                                    .allowed(
                                            player,
                                            entry,
                                            action.equals("take") || action.equals("drop"))) return;
                            var block = plugin.manager().block(entry.state);
                            if (block == null
                                    || !plugin.worldListener()
                                            .canInteract(player, block.getBlock())) return;
                            switch (action) {
                                case "previous" -> open(player, entry, session.page - 1);
                                case "next" -> open(player, entry, session.page + 1);
                                case "sell" -> plugin.manager().sell(player, entry);
                                case "take" -> take(player, entry);
                                case "drop" -> drop(player, entry);
                                default ->
                                        throw new IllegalStateException("Unbekannte GUI-Aktion.");
                            }
                        });
    }

    @EventHandler
    public void dragged(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Session)
            event.setCancelled(true);
    }

    public void refresh() {
        if (plugin.manager() == null) return;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!(player.getOpenInventory().getTopInventory().getHolder()
                    instanceof Session session)) continue;
            var entry = plugin.manager().entry(session.spawner);
            if (entry == null
                    || !entry.loaded
                    || !entry.state.position().world().equals(player.getWorld().getUID())
                    || entry.state
                                    .position()
                                    .distanceSquared(player.getX(), player.getY(), player.getZ())
                            > 64
                    || !entry.state.canManage(player.getUniqueId())
                    || !plugin.hasPermission(player, "easyspawners.use")
                    || !plugin.settings().enabled(player.getWorld().getName())) {
                player.closeInventory();
                continue;
            }
            render(session, entry);
        }
    }

    private void take(Player player, SpawnerManager.Entry entry) {
        if (entry.state.stock().isEmpty()) {
            plugin.messages().send(player, "empty");
            return;
        }
        InventoryDelivery delivery = InventoryDelivery.plan(player, entry.state.stock());
        if (delivery.delivered().isEmpty()) {
            plugin.messages().send(player, "inventory-full");
            return;
        }
        SpawnerState after = subtract(entry.state, delivery.delivered());
        plugin.manager()
                .mutate(
                        player,
                        entry,
                        after,
                        "TAKE",
                        delivery.delivered().toString(),
                        () ->
                                entry.state.isOwner(player.getUniqueId())
                                        && protection(player, entry)
                                        && delivery.apply(player),
                        () ->
                                plugin.messages()
                                        .send(
                                                player,
                                                "transferred",
                                                Map.of(
                                                        "amount",
                                                        SpawnerState.total(delivery.delivered()))));
    }

    private void drop(Player player, SpawnerManager.Entry entry) {
        if (entry.state.stock().isEmpty()) {
            plugin.messages().send(player, "empty");
            return;
        }
        Map<String, Long> selected = new LinkedHashMap<>();
        List<ItemStack> outputs = new ArrayList<>();
        for (var item :
                entry.state.stock().entrySet().stream()
                        .sorted(Map.Entry.comparingByKey())
                        .toList()) {
            Material material = Material.valueOf(item.getKey());
            long left = item.getValue();
            while (left > 0 && outputs.size() < plugin.settings().dropStacks()) {
                int amount = (int) Math.min(left, material.getMaxStackSize());
                outputs.add(new ItemStack(material, amount));
                selected.merge(item.getKey(), (long) amount, Math::addExact);
                left -= amount;
            }
            if (outputs.size() >= plugin.settings().dropStacks()) break;
        }
        var after = subtract(entry.state, selected);
        plugin.manager()
                .mutate(
                        player,
                        entry,
                        after,
                        "DROP",
                        selected.toString(),
                        () -> {
                            if (!entry.state.isOwner(player.getUniqueId())
                                    || !protection(player, entry)) return false;
                            var block = plugin.manager().block(entry.state);
                            if (block == null) return false;
                            var point = block.getLocation().add(0.5, 1.1, 0.5);
                            int spawned = 0;
                            for (ItemStack output : outputs) {
                                var entity = block.getWorld().dropItem(point, output.clone());
                                if (!entity.isValid()) {
                                    if (spawned == 0) return false;
                                    throw new IllegalStateException(
                                            "ItemSpawnEvent hat eine teilweise Ausgabe abgebrochen.");
                                }
                                spawned++;
                            }
                            return true;
                        },
                        () ->
                                plugin.messages()
                                        .send(
                                                player,
                                                "transferred",
                                                Map.of("amount", SpawnerState.total(selected))));
    }

    private boolean protection(Player player, SpawnerManager.Entry entry) {
        var block = plugin.manager().block(entry.state);
        return block != null
                && plugin.hasPermission(player, "easyspawners.use")
                && plugin.worldListener().canInteract(player, block.getBlock());
    }

    private static SpawnerState subtract(SpawnerState state, Map<String, Long> delivered) {
        var stock = new HashMap<>(state.stock());
        delivered.forEach(
                (key, amount) -> {
                    long rest = stock.getOrDefault(key, 0L) - amount;
                    if (rest < 0) throw new IllegalStateException("Lootmenge inkonsistent.");
                    if (rest == 0) stock.remove(key);
                    else stock.put(key, rest);
                });
        return state.withStock(stock);
    }

    public void close() {
        for (Player player : Bukkit.getOnlinePlayers())
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof Session)
                player.closeInventory();
    }
}
