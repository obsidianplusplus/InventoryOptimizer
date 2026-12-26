package cn.panda.inventoryoptimizer.gui;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/** 页面身份由独立 holder 和玩家 UUID 确定，不依赖可被其他插件复用的标题。 */
final class MenuPage implements InventoryHolder {
    private final UUID owner;
    private final Inventory inventory;
    private final String title;
    private final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();
    private boolean queued;

    MenuPage(Player player, String title) {
        owner = player.getUniqueId();
        this.title = title;
        inventory = Bukkit.createInventory(this, 54, "§3背包助手  §8/  " + title);
        ItemStack edge = icon(Material.GRAY_STAINED_GLASS_PANE, " ");
        ItemStack accent = icon(Material.CYAN_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < 9; i++) {
            inventory.setItem(i, i == 0 || i == 8 ? accent : edge);
            inventory.setItem(45 + i, edge);
        }
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    void show(Player player) {
        // 连续锁格、切换模式时就地更新，避免反复关开界面和重置鼠标位置。
        if (player.getOpenInventory().getTopInventory().getHolder() instanceof MenuPage current
                && owner.equals(current.owner) && title.equals(current.title)) {
            current.actions.clear();
            current.actions.putAll(actions);
            for (int i = 0; i < inventory.getSize(); i++) {
                var next = inventory.getItem(i);
                if (!Objects.equals(next, current.inventory.getItem(i))) current.inventory.setItem(i, next);
            }
            return;
        }
        player.openInventory(inventory);
    }

    void put(int slot, ItemStack item) {
        inventory.setItem(slot, item);
    }

    void button(int slot, ItemStack item, Runnable action) {
        button(slot, item, click -> action.run());
    }

    void button(int slot, ItemStack item, Consumer<ClickType> action) {
        put(slot, item);
        actions.put(slot, action);
    }

    Runnable select(Player player, int slot, ClickType click) {
        if (queued || !owner.equals(player.getUniqueId()) || (click != ClickType.LEFT && click != ClickType.RIGHT)) {
            return null;
        }
        var action = actions.get(slot);
        if (action == null) return null;
        queued = true;
        return () -> {
            queued = false;
            action.accept(click);
        };
    }

    static int storageSlot(int raw) {
        if (raw < 9 || raw >= 45) throw new IllegalArgumentException("Outside storage grid");
        return raw < 36 ? raw : raw - 36;
    }

    static ItemStack icon(Material type, String name, String... lines) {
        return icon(type, 1, name, false, List.of(lines));
    }

    // 只创建展示图标，菜单永远不持有玩家背包中的实际物品引用。
    static ItemStack icon(Material type, int count, String name, boolean shine, List<String> lore) {
        ItemStack display = new ItemStack(type, Math.clamp(count, 1, 64));
        var meta = display.getItemMeta();
        if (name != null) meta.setDisplayName(name);
        if (!lore.isEmpty()) meta.setLore(lore);
        if (shine) meta.setEnchantmentGlintOverride(true);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        display.setItemMeta(meta);
        return display;
    }
}
