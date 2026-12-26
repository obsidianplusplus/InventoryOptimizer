package cn.panda.inventoryoptimizer.gui;

import cn.panda.inventoryoptimizer.InventoryOptimizer;
import cn.panda.inventoryoptimizer.InventoryService;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.plugin.java.JavaPlugin;

public final class MenuListener implements Listener {
    private final JavaPlugin plugin;

    public MenuListener(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void click(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof MenuPage page)) return;
        boolean blocked = event.isCancelled();
        // 连同下方背包、数字键、Shift 及双击一并拦截，不能取走图标或向菜单存放物品。
        event.setCancelled(true);
        if (blocked || !(event.getWhoClicked() instanceof Player player)) return;
        Runnable action = page.select(player, event.getRawSlot(), event.getClick());
        if (action == null) return;
        // Bukkit 在 InventoryClickEvent 内仍在处理物品事务，切页和写回放到下一刻。
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!player.isOnline() || player.getOpenInventory().getTopInventory().getHolder() != page) return;
            if (!player.hasPermission(InventoryOptimizer.PERMISSION) || player.isDead()
                    || (player.getGameMode() != GameMode.SURVIVAL && player.getGameMode() != GameMode.ADVENTURE)
                    || !InventoryService.empty(player.getItemOnCursor())) {
                player.closeInventory();
                return;
            }
            action.run();
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void drag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof MenuPage) event.setCancelled(true);
    }

    public static void closeIfOpen(Player player) {
        if (player.getOpenInventory().getTopInventory().getHolder() instanceof MenuPage) player.closeInventory();
    }
}
