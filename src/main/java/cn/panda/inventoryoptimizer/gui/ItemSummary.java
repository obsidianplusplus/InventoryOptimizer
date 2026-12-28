package cn.panda.inventoryoptimizer.gui;

import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static cn.panda.inventoryoptimizer.InventoryService.empty;
import static cn.panda.inventoryoptimizer.gui.MenuPage.icon;

/** 只展示摘要，不复制真实物品的附魔、容器内容或插件数据到菜单。 */
final class ItemSummary {
    private ItemSummary() {}

    /** 按原始槽位顺序编号。数量不同但组件相同的堆共用编号，只有一种款式时省略。 */
    static int[] variants(ItemStack[] items) {
        var groups = new EnumMap<Material, List<ItemStack>>(Material.class);
        int[] result = new int[items.length];
        for (int i = 0; i < items.length; i++) {
            ItemStack item = items[i];
            if (item == null || item.getType() == Material.AIR) continue;
            var group = groups.computeIfAbsent(item.getType(), key -> new ArrayList<>());
            int index = 0;
            while (index < group.size() && !item.isSimilar(group.get(index))) index++;
            if (index == group.size()) group.add(item);
            result[i] = index + 1;
        }
        for (int i = 0; i < items.length; i++) {
            if (result[i] == 1 && groups.get(items[i].getType()).size() == 1) result[i] = 0;
        }
        return result;
    }

    static String quantity(int count, int variant) {
        return "§7数量  §f" + count + (variant > 0 ? "   §7款式  §b#" + variant : "");
    }

    static ItemStack cell(ItemStack item, int variant, boolean shine, Material pane, List<String> lines) {
        if (empty(item)) return icon(pane, 1, "§7空格", false, lines);
        var lore = new ArrayList<>(lines);
        lore.add(quantity(item.getAmount(), variant));
        var meta = item.getItemMeta();
        String name = null;
        if (meta != null && !meta.isHideTooltip()) {
            // Spigot 和 Paper 的部分隐藏标记名称不同。
            var hidden = meta.getItemFlags().stream().map(Enum::name).collect(Collectors.toSet());
            if (meta.hasDisplayName() && !hidden.contains("HIDE_CUSTOM_NAME")) name = meta.getDisplayName();
            else if (meta.hasItemName() && !hidden.contains("HIDE_ITEM_NAME")) name = meta.getItemName();
            if (meta.isUnbreakable()) {
                if (!hidden.contains("HIDE_UNBREAKABLE")) lore.add("§9无法破坏");
            } else if (meta instanceof Damageable damage && !hidden.contains("HIDE_DAMAGE")
                    && !hidden.contains("HIDE_MAX_DAMAGE")) {
                int max = damage.hasMaxDamage() ? damage.getMaxDamage() : item.getType().getMaxDurability();
                if (max > 0) lore.add("§7耐久  §f" + Math.max(0, max - damage.getDamage()) + " / " + max);
            }
            if (!hidden.contains("HIDE_ENCHANTS") && !hidden.contains("HIDE_ENCHANTMENTS")) {
                if (meta.hasEnchants()) addEnchants(lore, meta.getEnchants());
                if (meta instanceof EnchantmentStorageMeta book && book.hasStoredEnchants()
                        && !hidden.contains("HIDE_STORED_ENCHANTS") && !hidden.contains("HIDE_STORED_ENCHANTMENTS")) {
                    addEnchants(lore, book.getStoredEnchants());
                }
            }
        }
        return icon(item.getType(), item.getAmount(), name, shine, lore);
    }

    static void addEnchants(List<String> lore, Map<? extends Keyed, Integer> enchants) {
        enchants.entrySet().stream().map(entry -> {
            var key = entry.getKey().getKey();
            return ("minecraft".equals(key.getNamespace()) ? key.getKey() : key.toString()) + " " + entry.getValue();
        }).sorted().limit(3).forEach(label -> lore.add("§7附魔  §d" + label));
        if (enchants.size() > 3) lore.add("§7另有 " + (enchants.size() - 3) + " 项附魔");
    }
}
