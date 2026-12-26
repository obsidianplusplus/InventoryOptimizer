package cn.panda.inventoryoptimizer;

import cn.panda.inventoryoptimizer.algorithm.InventoryPlanner;
import cn.panda.inventoryoptimizer.algorithm.InventoryPlanner.Mode;
import cn.panda.inventoryoptimizer.algorithm.InventoryPlanner.Stack;
import cn.panda.inventoryoptimizer.data.DataManager;
import cn.panda.inventoryoptimizer.data.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static cn.panda.inventoryoptimizer.SlotMoves.SIZE;

/** 读取背包、验证排列和写入物品均在主线程的同一刻完成。 */
public final class InventoryService {
    public enum Result { CHANGED, UNCHANGED, BUSY, EXPIRED, STALE, LOCKED }

    public record Preview(ItemStack[] before, int[] source, int[] inverse, boolean includeHotbar, Mode mode) {
        public boolean changed(int slot) {
            return !Objects.equals(before[slot], before[source[slot]]);
        }

        public int changes() {
            int count = 0;
            for (int i = 0; i < SIZE; i++) if (changed(i)) count++;
            return count;
        }
    }

    private record Undo(ItemStack[] expected, int[] inverse, long expires) {}
    private record Pickups(Set<Integer> occupied, Set<String> materials) {}
    private record Pending(Pickups pickups, BukkitTask task) {}

    private final JavaPlugin plugin;
    private final DataManager profiles;
    private final Settings settings;
    private final Map<UUID, Undo> undo = new HashMap<>();
    private final Map<UUID, Pending> pending = new HashMap<>();
    private final Map<UUID, Long> resumeAt = new HashMap<>();

    public InventoryService(JavaPlugin plugin, DataManager profiles, Settings settings) {
        this.plugin = plugin;
        this.profiles = profiles;
        this.settings = settings;
    }

    public static boolean empty(ItemStack item) {
        return item == null || item.getType().isAir();
    }

    public static boolean safe(Player player) {
        return player.isOnline() && !player.isDead()
                && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE)
                && player.getOpenInventory().getType() == InventoryType.CRAFTING
                && empty(player.getItemOnCursor()) && !player.isHandRaised();
    }

    public void cancelPending(UUID id) {
        Pending request = pending.remove(id);
        if (request != null) request.task().cancel();
    }

    public void pause(UUID id) {
        cancelPending(id);
        resumeAt.put(id, System.nanoTime() + TimeUnit.SECONDS.toNanos(settings.cooldownSeconds()));
    }

    public void forget(UUID id) {
        cancelPending(id);
        resumeAt.remove(id);
        undo.remove(id);
    }

    public void expireUndo() {
        long now = System.nanoTime();
        undo.values().removeIf(entry -> now - entry.expires() >= 0);
    }

    /** 第一件有明确偏好的物品进入背包前，记录已有物品的位置。连续拾取只执行一次整理。 */
    public void pickup(Player player, String material) {
        UUID id = player.getUniqueId();
        Long resume = resumeAt.get(id);
        if (resume != null && System.nanoTime() - resume < 0) return;
        PlayerData data = profiles.get(id);
        if (!data.automatic(settings.automaticByDefault())) return;
        if (!data.ready(settings.learningThreshold()) && data.pinnedSlot(material) < 0) return;
        if (!pending.containsKey(id) && !InventoryPlanner.canAutoPlace(material, data, data.lockedSlots())) return;
        if (!safe(player)) {
            cancelPending(id);
            return;
        }
        Pending previous = pending.remove(id);
        Pickups pickups;
        if (previous == null) {
            ItemStack[] before = player.getInventory().getStorageContents();
            if (before.length != SIZE) return;
            pickups = new Pickups(new HashSet<>(), new HashSet<>());
            for (int slot = 0; slot < SIZE; slot++) {
                if (!empty(before[slot])) pickups.occupied().add(slot);
            }
        } else {
            previous.task().cancel();
            pickups = previous.pickups();
        }
        pickups.materials().add(material);
        BukkitTask task = plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (pending.remove(id) == null || !player.isOnline()
                    || !player.hasPermission(InventoryOptimizer.PERMISSION)) return;
            PlayerData current = profiles.get(id);
            if (!current.automatic(settings.automaticByDefault())) return;
            pause(id);
            arrange(player, current, false, pickups, null);
        }, settings.delayTicks());
        pending.put(id, new Pending(pickups, task));
    }

    public Result optimize(Player player, boolean includeHotbar) {
        pause(player.getUniqueId());
        return arrange(player, profiles.get(player.getUniqueId()), includeHotbar, null, null);
    }

    public int undoSecondsLeft(UUID id) {
        Undo entry = undo.get(id);
        if (entry == null) return 0;
        return (int) Math.max(0, Math.ceil((entry.expires() - System.nanoTime()) / 1_000_000_000.0));
    }

    public Preview preview(Player player, boolean includeHotbar) {
        PlayerData data = profiles.get(player.getUniqueId());
        ItemStack[] contents = snapshot(player.getInventory().getStorageContents());
        if (!data.available() || contents.length != SIZE) return null;
        return plan(player.getInventory(), contents, data, includeHotbar, null);
    }

    public Result apply(Player player, Preview preview) {
        pause(player.getUniqueId());
        return arrange(player, profiles.get(player.getUniqueId()), preview.includeHotbar(), null, preview);
    }

    private Result arrange(Player player, PlayerData data, boolean includeHotbar, Pickups pickups, Preview preview) {
        if (!data.available() || !safe(player)) return Result.BUSY;
        PlayerInventory inventory = player.getInventory();
        ItemStack[] before = inventory.getStorageContents();
        if (before.length != SIZE) return Result.BUSY;

        Preview next = plan(inventory, before, data, includeHotbar, pickups);
        // 打开菜单后可能发生拾取、切换手持格或其他插件改动，必须重新计算并比对。
        if (preview != null && (next.mode() != preview.mode() || !Arrays.equals(before, preview.before())
                || !Arrays.equals(next.source(), preview.source()))) return Result.STALE;
        if (next.changes() == 0) return Result.UNCHANGED;

        int[] order = next.source();
        ItemStack[] expected = new ItemStack[SIZE];
        for (int i = 0; i < SIZE; i++) expected[i] = before[order[i]];
        // 快照只用于比对。撤销按反向排列移动当前物品，绝不从旧快照发放物品。
        ItemStack[] check = snapshot(expected);
        SlotMoves.write(snapshot(before), order, inventory::setItem);
        undo.put(player.getUniqueId(), new Undo(check, next.inverse(),
                System.nanoTime() + TimeUnit.SECONDS.toNanos(settings.undoSeconds())));
        return Result.CHANGED;
    }

    private static Preview plan(PlayerInventory inventory, ItemStack[] before, PlayerData data,
                                boolean includeHotbar, Pickups pickups) {
        Set<Integer> locked = new HashSet<>(data.lockedSlots());
        locked.add(inventory.getHeldItemSlot());
        if (!includeHotbar) {
            for (int i = 0; i < 9; i++) locked.add(i);
        }
        boolean automatic = pickups != null;
        if (automatic) locked.addAll(pickups.occupied());
        Stack[] input = new Stack[SIZE];
        for (int i = 0; i < SIZE; i++) {
            ItemStack item = before[i];
            if (empty(item)) {
                before[i] = null;
            } else {
                String material = item.getType().name();
                if (automatic && !pickups.materials().contains(material)) locked.add(i);
                input[i] = new Stack(material, item.getAmount(), item.getType().isBlock());
            }
        }

        Mode mode = automatic || includeHotbar ? Mode.SMART : data.mode();
        int[] order = InventoryPlanner.plan(input, data, locked, automatic, mode);
        return new Preview(before, order, SlotMoves.inverse(order, locked), includeHotbar, mode);
    }

    public Result undo(Player player) {
        UUID id = player.getUniqueId();
        pause(id);
        Undo entry = undo.get(id);
        if (entry == null || System.nanoTime() - entry.expires() >= 0) {
            undo.remove(id);
            return Result.EXPIRED;
        }
        if (!safe(player)) return Result.BUSY;
        PlayerInventory inventory = player.getInventory();
        ItemStack[] current = snapshot(inventory.getStorageContents());
        if (!Arrays.equals(current, entry.expected())) {
            undo.remove(id);
            return Result.STALE;
        }
        Set<Integer> locks = profiles.get(id).lockedSlots();
        for (int i = 0; i < SIZE; i++) {
            if (entry.inverse()[i] != i && (locks.contains(i) || inventory.getHeldItemSlot() == i)) {
                return Result.LOCKED;
            }
        }
        SlotMoves.write(current, entry.inverse(), inventory::setItem);
        undo.remove(id);
        return Result.CHANGED;
    }

    private static ItemStack[] snapshot(ItemStack[] items) {
        ItemStack[] copy = new ItemStack[items.length];
        for (int i = 0; i < items.length; i++) {
            if (!empty(items[i])) copy[i] = items[i].clone();
        }
        return copy;
    }
}
