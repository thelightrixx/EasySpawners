package de.lightrixx.easyspawners.gui;

import de.lightrixx.easyspawners.EasySpawnersPlugin;
import de.lightrixx.easyspawners.model.SpawnerDirectory;
import de.lightrixx.easyspawners.model.SpawnerState;
import de.lightrixx.easyspawners.service.SpawnerManager;
import de.lightrixx.easyspawners.world.InventoryDelivery;

import net.kyori.adventure.text.Component;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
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
    public static final class DirectorySession implements InventoryHolder {
        final UUID player;
        final SpawnerDirectory request;
        final Map<Integer, SpawnerState> entries = new HashMap<>();
        boolean loading = true, more;
        Inventory inventory;

        DirectorySession(SpawnerDirectory request) {
            this.player = request.player();
            this.request = request;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    private record LootSlot(String material, int stackSize) {}

    public static final class Session implements InventoryHolder {
        final UUID player, spawner;
        final int page;
        final SpawnerDirectory overview;
        final Map<Integer, String> buttons = new HashMap<>();
        final Map<Integer, LootSlot> loot = new HashMap<>();
        Inventory inventory;

        Session(SpawnerDirectory overview, UUID spawner, int page) {
            this.player = overview.player();
            this.overview = overview;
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
        open(
                player,
                entry,
                requestedPage,
                new SpawnerDirectory(player.getUniqueId(), SpawnerDirectory.Scope.OWNED, "", 1));
    }

    private void open(
            Player player,
            SpawnerManager.Entry entry,
            int requestedPage,
            SpawnerDirectory overview) {
        if (!plugin.manager().allowed(player, entry, false)) return;
        var state = entry.state;
        var type = plugin.settings().types().get(state.type());
        int pages = Math.max(1, (state.stock().size() + 35) / 36),
                page = Math.max(0, Math.min(requestedPage, pages - 1));
        Session session = new Session(overview, state.id(), page);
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
                                                "name",
                                                state.label().isEmpty()
                                                        ? (type == null
                                                                ? state.type()
                                                                : type.name())
                                                        : state.label(),
                                                "page",
                                                page + 1,
                                                "pages",
                                                pages)));
        render(session, entry);
        player.openInventory(session.inventory);
    }

    private void render(Session session, SpawnerManager.Entry entry) {
        var state = entry.state;
        session.inventory.clear();
        var values = values(state);
        var info = display("info", Material.SPAWNER, values);
        session.inventory.setItem(4, info);
        session.loot.clear();
        boolean owner = state.isOwner(session.player);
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
            ItemStack display = new ItemStack(material);
            int stackSize = display.getMaxStackSize();
            display.setAmount((int) Math.min(item.getValue(), stackSize));
            if (owner) session.loot.put(slot, new LootSlot(item.getKey(), stackSize));
            var lore =
                    description(
                            owner ? "loot.owner" : "loot.viewer",
                            Map.of("amount", item.getValue()));
            display.editMeta(meta -> meta.lore(lore));
            session.inventory.setItem(slot++, display);
        }
        session.buttons.clear();
        Player viewer = Bukkit.getPlayer(session.player);
        for (String action :
                new String[] {
                    "previous", "next", "sell", "take", "drop", "close", "overview", "production"
                }) {
            if (action.equals("overview")
                    && (viewer == null || !plugin.hasPermission(viewer, "easyspawners.menu")))
                continue;
            if (action.equals("production")
                    && (viewer == null
                            || !state.isOwner(session.player)
                            || !plugin.hasPermission(viewer, "easyspawners.configure"))) continue;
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
                    meta -> {
                        meta.displayName(
                                plugin.messages()
                                        .render(
                                                plugin.settings().gui().getString(path + ".name"),
                                                values));
                        if (action.equals("sell")
                                && state.owner() != null
                                && !state.stock().isEmpty()) {
                            meta.lore(saleDescription(state, session.player));
                        }
                    });
            session.inventory.setItem(buttonSlot, button);
            session.buttons.put(buttonSlot, action);
        }
    }

    private List<Component> saleDescription(SpawnerState state, UUID viewer) {
        var preview = plugin.manager().salePreview(state, viewer);
        if (preview.isEmpty()) return description("sale.unavailable", Map.of());
        var amounts = preview.get();
        return description(
                state.isOwner(viewer) ? "sale.owner" : "sale.manager",
                Map.of("seller", amounts.seller(), "owner", amounts.owner()));
    }

    @EventHandler
    public void clicked(InventoryClickEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof DirectorySession directory) {
            directoryClicked(event, directory);
            return;
        }
        if (!(event.getView().getTopInventory().getHolder() instanceof Session session)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)
                || !session.player.equals(player.getUniqueId())
                || event.getRawSlot() < 0
                || event.getRawSlot() >= 54) return;
        // Der Slot kann bei der nächsten Aktualisierung schon eine andere Lootart zeigen.
        LootSlot loot = session.loot.get(event.getRawSlot());
        ClickType click = event.getClick();
        if (loot != null && click != ClickType.LEFT && click != ClickType.RIGHT) return;
        String action = loot == null ? session.buttons.get(event.getRawSlot()) : "take";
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
                            if (action.equals("overview")) {
                                var request = session.overview;
                                openDirectory(
                                        player, request.scope(), request.search(), request.page());
                                return;
                            }
                            var entry = plugin.manager().entry(session.spawner);
                            if (!plugin.manager()
                                    .allowed(
                                            player,
                                            entry,
                                            action.equals("take")
                                                    || action.equals("drop")
                                                    || action.equals("production"))) return;
                            var block = plugin.manager().block(entry.state);
                            if (block == null
                                    || !plugin.worldListener()
                                            .canInteract(player, block.getBlock())) return;
                            switch (action) {
                                case "previous" ->
                                        open(player, entry, session.page - 1, session.overview);
                                case "next" ->
                                        open(player, entry, session.page + 1, session.overview);
                                case "sell" -> plugin.manager().sell(player, entry);
                                case "take" -> take(player, entry, loot, click == ClickType.LEFT);
                                case "drop" -> drop(player, entry);
                                case "production" ->
                                        plugin.manager()
                                                .configure(
                                                        player,
                                                        entry,
                                                        entry.state.label(),
                                                        !entry.state.paused());
                                default ->
                                        throw new IllegalStateException("Unbekannte GUI-Aktion.");
                            }
                        });
    }

    @EventHandler
    public void dragged(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Session
                || event.getView().getTopInventory().getHolder() instanceof DirectorySession)
            event.setCancelled(true);
    }

    public void refresh() {
        if (plugin.manager() == null) return;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getOpenInventory().getTopInventory().getHolder()
                    instanceof DirectorySession) {
                if (!plugin.hasPermission(player, "easyspawners.use")
                        || !plugin.hasPermission(player, "easyspawners.menu"))
                    player.closeInventory();
                continue;
            }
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

    public void openDirectory(
            Player player, SpawnerDirectory.Scope scope, String search, int page) {
        if (plugin.manager() == null) {
            plugin.messages().send(player, "not-ready");
            return;
        }
        if (player.getOpenInventory().getTopInventory().getHolder()
                        instanceof DirectorySession current
                && current.loading) return;
        var session =
                new DirectorySession(
                        new SpawnerDirectory(player.getUniqueId(), scope, search, page));
        var values = Map.of("scope", scopeName(scope), "page", page, "search", search);
        session.inventory =
                Bukkit.createInventory(
                        session,
                        54,
                        plugin.messages()
                                .render(
                                        plugin.settings().gui().getString("overview.title"),
                                        values));
        session.inventory.setItem(22, display("overview.loading", Material.CLOCK, values));
        player.openInventory(session.inventory);
        if (!plugin.manager()
                .directory(
                        player,
                        session.request,
                        result -> {
                            if (!player.isOnline()
                                    || player.getOpenInventory().getTopInventory().getHolder()
                                            != session) return;
                            session.loading = false;
                            if (result == null) {
                                player.closeInventory();
                                return;
                            }
                            session.more = result.more() && page < 10000;
                            renderDirectory(session, result.entries());
                        })) {
            session.loading = false;
            player.closeInventory();
        }
    }

    private void renderDirectory(DirectorySession session, List<SpawnerState> entries) {
        session.inventory.clear();
        session.entries.clear();
        var values =
                Map.of(
                        "scope",
                        scopeName(session.request.scope()),
                        "page",
                        session.request.page(),
                        "search",
                        session.request.search().isEmpty() ? "alle" : session.request.search(),
                        "amount",
                        entries.size());
        session.inventory.setItem(4, display("overview.info", Material.BOOK, values));
        int slot = 9;
        for (SpawnerState state : entries) {
            session.inventory.setItem(
                    slot, display("overview.entry", Material.SPAWNER, values(state)));
            session.entries.put(slot++, state);
        }
        if (entries.isEmpty())
            session.inventory.setItem(22, display("overview.empty", Material.GLASS_BOTTLE, values));
        if (session.request.page() > 1)
            session.inventory.setItem(45, display("overview.previous", Material.ARROW, values));
        session.inventory.setItem(47, display("overview.scope", Material.PLAYER_HEAD, values));
        session.inventory.setItem(49, display("overview.refresh", Material.CLOCK, values));
        session.inventory.setItem(52, display("overview.close", Material.BARRIER, values));
        if (session.more)
            session.inventory.setItem(53, display("overview.next", Material.ARROW, values));
    }

    private void directoryClicked(InventoryClickEvent event, DirectorySession session) {
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)
                || !session.player.equals(player.getUniqueId())
                || event.getRawSlot() < 0
                || event.getRawSlot() >= 54
                || session.loading) return;
        int slot = event.getRawSlot();
        Bukkit.getScheduler()
                .runTask(
                        plugin,
                        () -> {
                            if (!player.isOnline()
                                    || player.getOpenInventory().getTopInventory().getHolder()
                                            != session
                                    || plugin.manager() == null) return;
                            if (slot == 52) {
                                player.closeInventory();
                                return;
                            }
                            if (!plugin.hasPermission(player, "easyspawners.menu")
                                    || !plugin.hasPermission(player, "easyspawners.use")) {
                                player.closeInventory();
                                return;
                            }
                            var request = session.request;
                            if (slot == 45 && request.page() > 1)
                                openDirectory(
                                        player,
                                        request.scope(),
                                        request.search(),
                                        request.page() - 1);
                            else if (slot == 53 && session.more)
                                openDirectory(
                                        player,
                                        request.scope(),
                                        request.search(),
                                        request.page() + 1);
                            else if (slot == 47)
                                openDirectory(
                                        player,
                                        request.scope() == SpawnerDirectory.Scope.OWNED
                                                ? SpawnerDirectory.Scope.TRUSTED
                                                : SpawnerDirectory.Scope.OWNED,
                                        request.search(),
                                        1);
                            else if (slot == 49)
                                openDirectory(
                                        player, request.scope(), request.search(), request.page());
                            else {
                                SpawnerState saved = session.entries.get(slot);
                                if (saved == null) return;
                                var entry = plugin.manager().entry(saved.id());
                                var state = entry == null ? saved : entry.state;
                                if (!request.includes(state)) {
                                    plugin.messages().send(player, "access-denied");
                                    return;
                                }
                                plugin.messages().send(player, "directory-location", values(state));
                                if (entry == null
                                        || !entry.loaded
                                        || !state.position()
                                                .world()
                                                .equals(player.getWorld().getUID())
                                        || state.position()
                                                        .distanceSquared(
                                                                player.getX(),
                                                                player.getY(),
                                                                player.getZ())
                                                > 64) return;
                                if (!plugin.manager().allowed(player, entry, false)) return;
                                var block = plugin.manager().block(state);
                                if (block != null
                                        && plugin.worldListener()
                                                .canInteract(player, block.getBlock()))
                                    open(player, entry, 0, request);
                            }
                        });
    }

    private String scopeName(SpawnerDirectory.Scope scope) {
        return plugin.settings()
                .gui()
                .getString(
                        scope == SpawnerDirectory.Scope.OWNED
                                ? "overview.owned"
                                : "overview.trusted");
    }

    private ItemStack display(String path, Material material, Map<String, ?> values) {
        var item = new ItemStack(material);
        item.editMeta(
                meta -> {
                    meta.displayName(
                            plugin.messages()
                                    .render(
                                            plugin.settings().gui().getString(path + ".name"),
                                            values));
                    meta.lore(description(path + ".lore", values));
                });
        return item;
    }

    private List<Component> description(String path, Map<String, ?> values) {
        return plugin.settings().gui().getStringList(path).stream()
                .map(line -> plugin.messages().render(line, values))
                .toList();
    }

    private Map<String, Object> values(SpawnerState state) {
        var type = plugin.settings().types().get(state.type());
        var world = Bukkit.getWorld(state.position().world());
        long capacity = plugin.manager().capacity(state);
        var values = new LinkedHashMap<String, Object>();
        values.put(
                "name",
                state.label().isEmpty()
                        ? (type == null ? state.type() : type.name())
                        : state.label());
        values.put("type", type == null ? state.type() : type.name());
        values.put("id", state.id());
        values.put("count", state.count());
        values.put("owner", state.owner() == null ? "Naturspawner" : state.ownerName());
        values.put("amount", state.total());
        values.put("capacity", capacity);
        values.put("percent", capacity == 0 ? "–" : Math.min(100, state.total() * 100 / capacity));
        values.put("value", plugin.manager().value(state));
        values.put("rate", plugin.manager().hourlyValue(state));
        values.put("state", plugin.manager().productionText(state));
        values.put(
                "production",
                plugin.settings()
                        .gui()
                        .getString(state.paused() ? "production.resume" : "production.pause"));
        values.put("share", plugin.settings().managerPercent());
        values.put("world", world == null ? state.position().world().toString() : world.getName());
        values.put("x", state.position().x());
        values.put("y", state.position().y());
        values.put("z", state.position().z());
        return values;
    }

    private void take(Player player, SpawnerManager.Entry entry, LootSlot loot, boolean oneStack) {
        var stock = entry.state.stock();
        if (loot != null) {
            long available = stock.getOrDefault(loot.material(), 0L);
            if (available == 0) {
                plugin.messages().send(player, "loot-unavailable");
                return;
            }
            stock =
                    Map.of(
                            loot.material(),
                            oneStack ? Math.min(available, loot.stackSize()) : available);
        }
        if (stock.isEmpty()) {
            plugin.messages().send(player, "empty");
            return;
        }
        InventoryDelivery delivery = InventoryDelivery.plan(player, stock);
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
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof Session
                    || player.getOpenInventory().getTopInventory().getHolder()
                            instanceof DirectorySession) player.closeInventory();
    }
}
