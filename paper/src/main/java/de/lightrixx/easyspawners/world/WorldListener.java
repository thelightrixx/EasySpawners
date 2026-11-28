package de.lightrixx.easyspawners.world;

import de.lightrixx.easyspawners.EasySpawnersPlugin;
import de.lightrixx.easyspawners.model.BlockPosition;
import de.lightrixx.easyspawners.model.SpawnerState;
import de.lightrixx.easyspawners.service.SpawnerManager;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.SpawnerSpawnEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkPopulateEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class WorldListener implements Listener {
    private final EasySpawnersPlugin plugin;
    private final Set<UUID> checkingInteract = new HashSet<>();
    private final Set<BlockPosition> checkingBreak = new HashSet<>();

    public WorldListener(EasySpawnersPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean enabled(Block block) {
        return block.getType() == Material.SPAWNER
                && plugin.settings().enabled(block.getWorld().getName());
    }

    @EventHandler
    public void loaded(ChunkLoadEvent event) {
        if (plugin.manager() != null) plugin.manager().scan(event.getChunk());
    }

    @EventHandler
    public void populated(ChunkPopulateEvent event) {
        if (plugin.manager() != null) plugin.manager().scan(event.getChunk());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void unloaded(ChunkUnloadEvent event) {
        if (plugin.manager() != null) plugin.manager().unload(event.getChunk());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void spawned(SpawnerSpawnEvent event) {
        if (event.getSpawner() != null && enabled(event.getSpawner().getBlock()))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void placed(BlockPlaceEvent event) {
        if (event.getBlockPlaced().getType() != Material.SPAWNER) return;
        String type = plugin.items().type(event.getItemInHand());
        if (type == null) {
            if (plugin.settings().enabled(event.getBlock().getWorld().getName()))
                event.setCancelled(true);
            return;
        }
        if (!plugin.settings().enabled(event.getBlock().getWorld().getName())) {
            event.setCancelled(true);
            plugin.messages().send(event.getPlayer(), "world-disabled");
            return;
        }
        if (plugin.manager() == null || !plugin.ready()) {
            event.setCancelled(true);
            plugin.messages().send(event.getPlayer(), "not-ready");
            return;
        }
        if (!plugin.hasPermission(event.getPlayer(), "easyspawners.use")) {
            event.setCancelled(true);
            plugin.messages().send(event.getPlayer(), "no-permission");
            return;
        }
        var state =
                new SpawnerState(
                        UUID.randomUUID(),
                        SpawnerManager.position(event.getBlock()),
                        type,
                        1,
                        event.getPlayer().getUniqueId(),
                        event.getPlayer().getName(),
                        Set.of(),
                        Map.of(),
                        0,
                        plugin.settings().minCycle(),
                        0);
        plugin.items().write((CreatureSpawner) event.getBlock().getState(), state, false);
        // Erst nach der vollständigen Event-Verarbeitung registrieren, auch wenn ein
        // später registrierter Schutzlistener das Platzieren noch abgebrochen hat.
        Bukkit.getScheduler()
                .runTask(
                        plugin,
                        () -> {
                            if (event.isCancelled() || plugin.manager() == null) return;
                            Block block = event.getBlock();
                            if (!block.getWorld()
                                    .isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)) return;
                            if (block.getState() instanceof CreatureSpawner spawner
                                    && state.id().equals(plugin.items().id(spawner)))
                                plugin.manager().placed(state);
                        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void interacted(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND
                || event.getAction() != Action.RIGHT_CLICK_BLOCK
                || event.getClickedBlock() == null
                || !enabled(event.getClickedBlock())
                || checkingInteract.contains(event.getPlayer().getUniqueId())) return;
        event.setUseInteractedBlock(Event.Result.DENY);
        event.setUseItemInHand(Event.Result.DENY);
        Player player = event.getPlayer();
        Block block = event.getClickedBlock();
        if (!canInteract(player, block)) return;
        if (plugin.manager() == null) {
            plugin.messages().send(player, "not-ready");
            return;
        }
        var entry = plugin.manager().at(block);
        if (!plugin.manager().allowed(player, entry, false)) return;
        String heldType = plugin.items().type(player.getInventory().getItemInMainHand());
        if (heldType == null) {
            plugin.menus().open(player, entry, 0);
            return;
        }
        if (!heldType.equals(entry.state.type())) {
            plugin.messages().send(player, "wrong-type");
            return;
        }
        if (entry.state.owner() == null) {
            plugin.messages().send(player, "wild");
            return;
        }
        int amount =
                Math.min(
                        plugin.settings().stackLimit() - entry.state.count(),
                        player.isSneaking()
                                ? player.getInventory().getItemInMainHand().getAmount()
                                : 1);
        if (amount <= 0) {
            plugin.messages().send(player, "stack-full");
            return;
        }
        SpawnerState next =
                entry.state.change(
                        entry.state.count() + amount,
                        entry.state.trusted(),
                        entry.state.stock(),
                        entry.state.credit(),
                        entry.state.remainingTicks());
        plugin.manager()
                .mutate(
                        player,
                        entry,
                        next,
                        "STACK",
                        "+" + amount + " " + heldType,
                        () -> {
                            ItemStack current = player.getInventory().getItemInMainHand();
                            if (!heldType.equals(plugin.items().type(current))
                                    || current.getAmount() < amount
                                    || !canInteract(player, block)
                                    || !entry.state.canManage(player.getUniqueId())) return false;
                            current.setAmount(current.getAmount() - amount);
                            player.getInventory().setItemInMainHand(current);
                            plugin.items().write((CreatureSpawner) block.getState(), next, true);
                            return true;
                        },
                        () ->
                                plugin.messages()
                                        .send(
                                                player,
                                                "stacked",
                                                Map.of("amount", amount, "count", next.count())));
    }

    public boolean canInteract(Player player, Block block) {
        checkingInteract.add(player.getUniqueId());
        try {
            var check =
                    new PlayerInteractEvent(
                            player,
                            Action.RIGHT_CLICK_BLOCK,
                            player.getInventory().getItemInMainHand(),
                            block,
                            BlockFace.UP,
                            EquipmentSlot.HAND);
            Bukkit.getPluginManager().callEvent(check);
            return check.useInteractedBlock() != Event.Result.DENY;
        } finally {
            checkingInteract.remove(player.getUniqueId());
        }
    }

    private boolean canBreak(Player player, Block block) {
        BlockPosition position = SpawnerManager.position(block);
        checkingBreak.add(position);
        try {
            var check = new BlockBreakEvent(block, player);
            Bukkit.getPluginManager().callEvent(check);
            return !check.isCancelled();
        } finally {
            checkingBreak.remove(position);
        }
    }

    private boolean silk(Player player) {
        var tool = player.getInventory().getItemInMainHand();
        return Tag.ITEMS_PICKAXES.isTagged(tool.getType())
                && tool.getEnchantmentLevel(Enchantment.SILK_TOUCH) > 0;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void broken(BlockBreakEvent event) {
        if (!enabled(event.getBlock())
                || checkingBreak.contains(SpawnerManager.position(event.getBlock()))) return;
        event.setCancelled(true);
        event.setDropItems(false);
        event.setExpToDrop(0);
        Player player = event.getPlayer();
        if (!plugin.hasPermission(player, "easyspawners.mine")) {
            plugin.messages().send(player, "no-permission");
            return;
        }
        if (!silk(player)) {
            plugin.messages().send(player, "silk-required");
            return;
        }
        if (plugin.manager() == null) {
            plugin.messages().send(player, "not-ready");
            return;
        }
        var entry = plugin.manager().at(event.getBlock());
        if (!plugin.manager().allowed(player, entry, false)) return;
        if (!entry.state.stock().isEmpty()) {
            plugin.messages().send(player, "empty-first");
            return;
        }
        int amount = player.isSneaking() ? entry.state.count() : 1;
        var delivery =
                InventoryDelivery.planItems(
                        player, plugin.items().item(entry.state.type(), 1), amount);
        if (!delivery.complete()) {
            plugin.messages().send(player, "inventory-full");
            return;
        }
        SpawnerState next =
                amount == entry.state.count()
                        ? null
                        : entry.state.change(
                                entry.state.count() - amount,
                                entry.state.trusted(),
                                Map.of(),
                                entry.state.credit()
                                        * (entry.state.count() - amount)
                                        / entry.state.count(),
                                entry.state.remainingTicks());
        plugin.manager()
                .mutate(
                        player,
                        entry,
                        next,
                        "MINE",
                        amount + " " + entry.state.type(),
                        () -> {
                            if (!plugin.hasPermission(player, "easyspawners.mine")
                                    || !silk(player)
                                    || !entry.state.canManage(player.getUniqueId())
                                    || !canBreak(player, event.getBlock())) return false;
                            if (!java.util.Arrays.equals(
                                    delivery.before(), player.getInventory().getStorageContents()))
                                return false;
                            if (next == null) event.getBlock().setType(Material.AIR, false);
                            else
                                plugin.items()
                                        .write(
                                                (CreatureSpawner) event.getBlock().getState(),
                                                next,
                                                true);
                            if (!delivery.apply(player))
                                throw new IllegalStateException(
                                        "Inventar während Übergabe verändert.");
                            return true;
                        },
                        () -> plugin.messages().send(player, "mined", Map.of("amount", amount)));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void exploded(EntityExplodeEvent event) {
        event.blockList().removeIf(this::enabled);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void exploded(BlockExplodeEvent event) {
        event.blockList().removeIf(this::enabled);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void piston(BlockPistonExtendEvent event) {
        if (event.getBlocks().stream().anyMatch(this::enabled)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void piston(BlockPistonRetractEvent event) {
        if (event.getBlocks().stream().anyMatch(this::enabled)) event.setCancelled(true);
    }
}
