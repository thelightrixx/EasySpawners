package de.lightrixx.easyspawners.world;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

public record InventoryDelivery(
        ItemStack[] before, ItemStack[] after, Map<String, Long> delivered) {
    public record Slots(ItemStack[] before, ItemStack[] after, boolean complete) {
        public boolean apply(Player player) {
            if (!complete || !Arrays.equals(before, player.getInventory().getStorageContents()))
                return false;
            player.getInventory().setStorageContents(copy(after));
            return true;
        }
    }

    public static Slots planItems(Player player, ItemStack pattern, int quantity) {
        if (quantity < 1) throw new IllegalArgumentException("Ungültige Itemmenge.");
        ItemStack[] before = copy(player.getInventory().getStorageContents()), after = copy(before);
        int left = quantity,
                max = Math.min(pattern.getMaxStackSize(), player.getInventory().getMaxStackSize());
        for (int i = 0; i < after.length && left > 0; i++) {
            ItemStack slot = after[i];
            if (slot != null && slot.isSimilar(pattern)) {
                int add = Math.min(left, Math.max(0, max - slot.getAmount()));
                slot.setAmount(slot.getAmount() + add);
                left -= add;
            }
        }
        for (int i = 0; i < after.length && left > 0; i++) {
            if (after[i] == null || after[i].getType().isAir()) {
                after[i] = pattern.clone();
                after[i].setAmount(Math.min(left, max));
                left -= after[i].getAmount();
            }
        }
        return new Slots(before, after, left == 0);
    }

    public static InventoryDelivery plan(Player player, Map<String, Long> stock) {
        ItemStack[] before = copy(player.getInventory().getStorageContents()), after = copy(before);
        Map<String, Long> delivered = new LinkedHashMap<>();
        for (var entry : stock.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            Material material = Material.valueOf(entry.getKey());
            ItemStack plain = new ItemStack(material);
            long left = entry.getValue();
            for (int i = 0; i < after.length && left > 0; i++) {
                ItemStack slot = after[i];
                if (slot != null && !slot.getType().isAir() && slot.isSimilar(plain)) {
                    int amount =
                            (int)
                                    Math.min(
                                            left,
                                            Math.max(
                                                    0,
                                                    Math.min(
                                                                    slot.getMaxStackSize(),
                                                                    player.getInventory()
                                                                            .getMaxStackSize())
                                                            - slot.getAmount()));
                    slot.setAmount(slot.getAmount() + amount);
                    left -= amount;
                }
            }
            for (int i = 0; i < after.length && left > 0; i++) {
                if (after[i] == null || after[i].getType().isAir()) {
                    int amount =
                            (int)
                                    Math.min(
                                            left,
                                            Math.min(
                                                    plain.getMaxStackSize(),
                                                    player.getInventory().getMaxStackSize()));
                    after[i] = new ItemStack(material, amount);
                    left -= amount;
                }
            }
            if (left < entry.getValue()) delivered.put(entry.getKey(), entry.getValue() - left);
        }
        return new InventoryDelivery(before, after, Map.copyOf(delivered));
    }

    public boolean apply(Player player) {
        if (!Arrays.equals(before, player.getInventory().getStorageContents())) return false;
        player.getInventory().setStorageContents(copy(after));
        return true;
    }

    public static boolean fits(Player player, ItemStack item) {
        long capacity = 0;
        for (ItemStack slot : player.getInventory().getStorageContents()) {
            if (slot == null || slot.getType().isAir())
                capacity +=
                        Math.min(item.getMaxStackSize(), player.getInventory().getMaxStackSize());
            else if (slot.isSimilar(item))
                capacity +=
                        Math.max(
                                0,
                                Math.min(
                                                slot.getMaxStackSize(),
                                                player.getInventory().getMaxStackSize())
                                        - slot.getAmount());
        }
        return capacity >= item.getAmount();
    }

    private static ItemStack[] copy(ItemStack[] content) {
        return Arrays.stream(content)
                .map(item -> item == null ? null : item.clone())
                .toArray(ItemStack[]::new);
    }
}
