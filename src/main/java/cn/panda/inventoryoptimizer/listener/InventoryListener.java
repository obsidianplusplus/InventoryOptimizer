package cn.panda.inventoryoptimizer.listener;

import cn.panda.inventoryoptimizer.InventoryOptimizer;
import cn.panda.inventoryoptimizer.InventoryService;
import cn.panda.inventoryoptimizer.data.DataManager;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import static cn.panda.inventoryoptimizer.InventoryService.empty;

public final class InventoryListener implements Listener {
    private final DataManager profiles;
    private final InventoryService inventory;

    public InventoryListener(DataManager profiles, InventoryService inventory) {
        this.profiles = profiles;
        this.inventory = inventory;
    }

    private static boolean eligible(Player player) {
        return (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE)
                && player.hasPermission(InventoryOptimizer.PERMISSION);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        profiles.join(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        var id = event.getPlayer().getUniqueId();
        inventory.forget(id);
        profiles.unload(id);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        inventory.forget(event.getEntity().getUniqueId());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        inventory.forget(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        // 部分入包时通常会并入旧堆，无法可靠地将这一批物品与原有物品分开。
        if (event.getRemaining() == 0 && event.getEntity() instanceof Player player && eligible(player)) {
            inventory.pickup(player, event.getItem().getItemStack());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        inventory.cancelPending(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        inventory.cancelPending(player.getUniqueId());
        if (!eligible(player) || !player.getInventory().equals(event.getClickedInventory())) return;

        // 放置操作记录光标上即将放入的物品，避免把被换出的物品当成偏好。
        int slot = event.getSlot();
        if (slot < 0 || slot >= 36) return;
        switch (event.getAction()) {
            case PLACE_ALL, PLACE_ONE, PLACE_SOME, SWAP_WITH_CURSOR -> place(player, event.getCursor(), slot);
            case HOTBAR_SWAP -> {
                int key = event.getHotbarButton();
                if (key >= 0 && key < 9 && key != slot) {
                    place(player, event.getCurrentItem(), key);
                    place(player, player.getInventory().getItem(key), slot);
                }
            }
            default -> { } // 快速转移或拿起操作没有指定目标格。
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        inventory.cancelPending(player.getUniqueId());
        if (!eligible(player) || event.getNewItems().size() != 1) return;
        event.getNewItems().forEach((raw, item) -> {
            if (player.getInventory().equals(event.getView().getInventory(raw))) {
                place(player, item, event.getView().convertSlot(raw));
            }
        });
    }

    private void place(Player player, ItemStack item, int slot) {
        if (!empty(item)) profiles.get(player.getUniqueId()).recordPlacement(item.getType().name(), slot);
    }

    private void use(Player player, ItemStack item) {
        if (!empty(item) && eligible(player)) {
            profiles.get(player.getUniqueId()).recordUse(item.getType().name(), player.getInventory().getHeldItemSlot());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        use(event.getPlayer(), event.getPlayer().getInventory().getItemInMainHand());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (event.getHand() == EquipmentSlot.HAND) use(event.getPlayer(), event.getItemInHand());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        if (event.getHand() == EquipmentSlot.HAND) use(event.getPlayer(), event.getItem());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent event) {
        if (event.getEntity() instanceof Player player) {
            inventory.pause(player.getUniqueId());
            if (event.getHand() == EquipmentSlot.HAND) use(player, event.getBow());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player) inventory.pause(player.getUniqueId());
        if (event instanceof EntityDamageByEntityEvent attack && attack.getDamager() instanceof Player attacker) {
            inventory.pause(attacker.getUniqueId());
            use(attacker, attacker.getInventory().getItemInMainHand());
        }
    }
}
