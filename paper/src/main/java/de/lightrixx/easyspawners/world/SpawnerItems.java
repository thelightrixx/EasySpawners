package de.lightrixx.easyspawners.world;

import de.lightrixx.easyspawners.core.Settings;
import de.lightrixx.easyspawners.model.BlockPosition;
import de.lightrixx.easyspawners.model.SpawnerState;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

public final class SpawnerItems {
    private final NamespacedKey itemType, id, instance, type, units, owner, ownerName, registered;
    private final Supplier<Settings> settings;

    public SpawnerItems(JavaPlugin plugin, Supplier<Settings> settings) {
        this.settings = settings;
        itemType = new NamespacedKey(plugin, "item_type");
        id = new NamespacedKey(plugin, "id");
        instance = new NamespacedKey(plugin, "instance");
        type = new NamespacedKey(plugin, "type");
        units = new NamespacedKey(plugin, "units");
        owner = new NamespacedKey(plugin, "owner");
        ownerName = new NamespacedKey(plugin, "owner_name");
        registered = new NamespacedKey(plugin, "registered");
    }

    public String type(ItemStack item) {
        if (item == null || item.getType() != Material.SPAWNER || !item.hasItemMeta()) return null;
        String value =
                item.getItemMeta()
                        .getPersistentDataContainer()
                        .get(itemType, PersistentDataType.STRING);
        return settings.get().types().containsKey(value == null ? "" : value) ? value : null;
    }

    public ItemStack item(String typeId, int amount) {
        var profile = settings.get().types().get(typeId);
        if (profile == null || amount < 1 || amount > 64)
            throw new IllegalArgumentException("Ungültiger Spawner-Itemstack.");
        var item = new ItemStack(Material.SPAWNER, amount);
        item.editMeta(
                meta -> {
                    meta.getPersistentDataContainer()
                            .set(itemType, PersistentDataType.STRING, typeId);
                    meta.displayName(Component.text(profile.name(), NamedTextColor.GOLD));
                    meta.lore(
                            List.of(
                                    Component.text(
                                            "Virtuelle Produktion · Behutsamkeit erforderlich",
                                            NamedTextColor.GRAY),
                                    Component.text(
                                            "Rechtsklick auf gleichen Spawner: zusammenfassen",
                                            NamedTextColor.DARK_GRAY)));
                });
        return item;
    }

    public UUID id(CreatureSpawner block) {
        String value = block.getPersistentDataContainer().get(id, PersistentDataType.STRING);
        if (value == null) return null;
        return UUID.fromString(value);
    }

    public boolean marked(CreatureSpawner block) {
        return block.getPersistentDataContainer().has(id);
    }

    public boolean registered(CreatureSpawner block) {
        return block.getPersistentDataContainer()
                        .getOrDefault(registered, PersistentDataType.BYTE, (byte) 0)
                == 1;
    }

    public void write(CreatureSpawner block, SpawnerState state, boolean saved) {
        var pdc = block.getPersistentDataContainer();
        if (state.id().toString().equals(pdc.get(id, PersistentDataType.STRING))
                && state.count() == pdc.getOrDefault(units, PersistentDataType.INTEGER, -1)
                && java.util.Objects.equals(
                        state.owner() == null ? null : state.owner().toString(),
                        pdc.get(owner, PersistentDataType.STRING))
                && registered(block) == saved
                && block.getSpawnCount() == 0) return;
        pdc.set(id, PersistentDataType.STRING, state.id().toString());
        pdc.set(instance, PersistentDataType.STRING, settings.get().instanceId().toString());
        pdc.set(type, PersistentDataType.STRING, state.type());
        pdc.set(units, PersistentDataType.INTEGER, state.count());
        pdc.set(ownerName, PersistentDataType.STRING, state.ownerName());
        if (state.owner() == null) pdc.remove(owner);
        else pdc.set(owner, PersistentDataType.STRING, state.owner().toString());
        pdc.set(registered, PersistentDataType.BYTE, saved ? (byte) 1 : (byte) 0);
        var profile = settings.get().types().get(state.type());
        if (profile != null) block.setSpawnedType(EntityType.valueOf(profile.entity()));
        block.setSpawnCount(0);
        block.update(true, false);
    }

    public SpawnerState recoverRegistration(CreatureSpawner block) {
        var pdc = block.getPersistentDataContainer();
        if (!settings.get()
                .instanceId()
                .toString()
                .equals(pdc.get(instance, PersistentDataType.STRING))) {
            throw new IllegalArgumentException("Spawner stammt von einer anderen Instanz.");
        }
        String profile = pdc.get(type, PersistentDataType.STRING),
                player = pdc.get(owner, PersistentDataType.STRING);
        if (profile == null || !settings.get().types().containsKey(profile))
            throw new IllegalArgumentException("Unbekannter Spawner-Typ.");
        var location = block.getLocation();
        return new SpawnerState(
                id(block),
                new BlockPosition(
                        block.getWorld().getUID(),
                        location.getBlockX(),
                        location.getBlockY(),
                        location.getBlockZ()),
                profile,
                pdc.getOrDefault(units, PersistentDataType.INTEGER, 1),
                player == null ? null : UUID.fromString(player),
                pdc.getOrDefault(ownerName, PersistentDataType.STRING, ""),
                Set.of(),
                Map.of(),
                0,
                settings.get().minCycle(),
                0);
    }
}
