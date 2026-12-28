package cn.panda.inventoryoptimizer.gui;

import cn.panda.inventoryoptimizer.InventoryService;
import cn.panda.inventoryoptimizer.InventoryService.Preview;
import cn.panda.inventoryoptimizer.Settings;
import cn.panda.inventoryoptimizer.algorithm.InventoryPlanner.Mode;
import cn.panda.inventoryoptimizer.data.PlayerData;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

import static cn.panda.inventoryoptimizer.InventoryService.empty;
import static cn.panda.inventoryoptimizer.gui.MenuPage.icon;

/** 每次打开菜单创建一份会话，关闭后不在插件中保留页面或玩家引用。 */
public final class InventoryMenu {
    private final Player player;
    private final PlayerData data;
    private final InventoryService service;
    private final Settings settings;

    public InventoryMenu(Player player, PlayerData data, InventoryService service, Settings settings) {
        this.player = player;
        this.data = data;
        this.service = service;
        this.settings = settings;
    }

    public void open(boolean preview) {
        if (!InventoryService.safe(player)) {
            report(InventoryService.Result.BUSY, false);
            return;
        }
        service.cancelPending(player.getUniqueId());
        if (preview) preview(false);
        else home();
    }

    public static String label(Mode mode) {
        return switch (mode) {
            case SMART -> "智能归位";
            case CATEGORY -> "分类排列";
            case COMPACT -> "仅压紧";
        };
    }

    private MenuPage page(String title) {
        MenuPage page = new MenuPage(player, title);
        page.button(45, icon(Material.ARROW, "§f返回首页"), this::home);
        return page;
    }

    private void home() {
        MenuPage page = new MenuPage(player, "我的背包");
        boolean auto = data.automatic(settings.automaticByDefault());
        int seconds = service.undoSecondsLeft(player.getUniqueId());
        page.put(4, icon(Material.ENDER_CHEST, "§b我的背包", "§7当前模式  §f" + label(data.mode()),
                "§7已锁定  §f" + data.lockedSlots().size() + " 格", "§7已学习  §f" + data.samples() + " 次"));
        page.button(11, icon(Material.SPYGLASS, "§b§l整理预览", "§7查看物品将移到哪里", "§f确认后才会整理"), () -> preview(false));
        page.button(13, icon(Material.COMPARATOR, "§e§l整理模式", "§7当前  §f" + label(data.mode()),
                "§7更换手动整理方式"), this::modes);
        page.button(15, icon(Material.TRIPWIRE_HOOK, "§6§l格子与绑定", "§7锁定物品或保留空位",
                "§7指定物品的常用位置"), this::layout);
        page.button(29, icon(auto ? Material.LIME_DYE : Material.GRAY_DYE, auto ? "§a§l自动归位  开启" : "§7§l自动归位  关闭",
                "§7只处理新拾取到主背包的物品", "§7点击" + (auto ? "关闭" : "开启") + "，不影响学习"), () -> {
            service.cancelPending(player.getUniqueId());
            data.setAutomatic(!auto);
            home();
        });
        page.button(31, icon(Material.WRITABLE_BOOK, "§d§l学习记录", "§7查看进度、常用物品和偏好位置"), this::stats);
        page.button(33, icon(Material.CLOCK, "§f§l撤销整理",
                seconds > 0 ? "§e打开本页时剩余约 " + seconds + " 秒" : "§7暂无可撤销的整理",
                "§7点击时重新检查时限与物品"), () -> {
            player.closeInventory();
            report(service.undo(player), true);
        });
        page.button(49, icon(Material.BARRIER, "§c关闭"), (Runnable) player::closeInventory);
        page.show(player);
    }

    private void modes() {
        MenuPage page = page("整理模式");
        page.put(4, icon(Material.COMPARATOR, "§e选择手动整理方式", "§7选择后保存，自动归位不受影响"));
        modeButton(page, 20, Mode.SMART, Material.ENDER_EYE, "按绑定和使用习惯分配位置", "多种物品争同一格时一起计算");
        modeButton(page, 22, Mode.CATEGORY, Material.BOOKSHELF, "将同类物品集中放置", "忽略位置偏好及材质绑定");
        modeButton(page, 24, Mode.COMPACT, Material.PISTON, "按原顺序向前填补空格", "保留物品堆，不拆分或合并");
        page.button(49, icon(Material.SPYGLASS, "§b预览当前模式"), () -> preview(false));
        page.show(player);
    }

    private void modeButton(MenuPage page, int slot, Mode mode, Material type, String line1, String line2) {
        boolean active = data.mode() == mode;
        page.button(slot, icon(active ? Material.EMERALD_BLOCK : type, (active ? "§a✔ " : "§f") + label(mode),
                "§7" + line1, "§7" + line2, active ? "§a使用中" : "§e点击选用"), () -> {
            data.setMode(mode);
            modes();
        });
    }

    private void preview(boolean includeHotbar) {
        Preview plan = service.preview(player, includeHotbar);
        if (plan == null) {
            player.closeInventory();
            report(InventoryService.Result.BUSY, false);
            return;
        }
        showPlan(plan, false);
    }

    private void showPlan(Preview plan, boolean original) {
        MenuPage page = page(original ? "整理前" : "整理预览");
        int changes = plan.changes();
        page.put(4, icon(Material.MAP, "§b" + label(plan.mode()) + "  §f" + changes + " 格变化",
                "§7发光的物品将移动，青色表示空位变化", "§7最后一排为快捷栏"));
        int[] variants = ItemSummary.variants(plan.before());
        for (int raw = 9; raw < 45; raw++) {
            int slot = MenuPage.storageSlot(raw);
            int source = plan.source()[slot];
            int shown = original ? slot : source;
            var item = plan.before()[shown];
            boolean moved = plan.changed(slot);
            String detail = !moved ? "§7位置不变"
                    : original ? (empty(item) ? "§e整理后填入" : "§e将移至第 " + (plan.inverse()[slot] + 1) + " 格")
                    : empty(item) ? "§b整理后腾空" : "§b来自第 " + (source + 1) + " 格";
            page.put(raw, ItemSummary.cell(item, variants[shown], moved,
                    moved ? Material.CYAN_STAINED_GLASS_PANE : Material.GRAY_STAINED_GLASS_PANE,
                    List.of("§f第 " + (slot + 1) + " 格", detail)));
        }
        page.button(47, icon(Material.GOLDEN_SWORD, plan.includeHotbar() ? "§e快捷栏  参与" : "§7快捷栏  保护",
                "§7参与时本次使用智能归位", "§7始终保护手持格和锁定格"), () -> preview(!plan.includeHotbar()));
        if (original) {
            page.button(49, icon(Material.SPYGLASS, "§b§l查看整理后", "§7返回预览，不会移动物品"),
                    () -> showPlan(plan, false));
        } else {
            page.button(49, icon(changes > 0 ? Material.LIME_CONCRETE : Material.LIGHT_GRAY_CONCRETE,
                    "§a§l应用整理", "§7仅在背包与预览一致时执行"), () -> {
                player.closeInventory();
                report(service.apply(player, plan), false);
            });
        }
        page.button(51, icon(Material.ENDER_EYE, original ? "§b结束对比" : "§b对比整理前"), () -> showPlan(plan, !original));
        page.button(53, icon(Material.SUNFLOWER, "§e刷新预览"), () -> preview(plan.includeHotbar()));
        page.show(player);
    }

    private void layout() {
        MenuPage page = page("格子与绑定");
        page.put(2, icon(Material.RED_STAINED_GLASS_PANE, "§c左键  锁定或解锁", "§7空格也能锁定，锁定优先于绑定"));
        page.put(4, icon(Material.TRIPWIRE_HOOK, "§6右键  绑定或解除", "§7将当前物品的材质绑定到这一格", "§7绑定无需等待学习"));
        page.put(6, icon(Material.GOLDEN_SWORD, "§e最后一排为快捷栏", "§7快捷栏绑定仅在允许调整快捷栏时生效"));
        ItemStack[] items = player.getInventory().getStorageContents();
        if (items.length != 36) {
            player.closeInventory();
            player.sendMessage("§7当前背包格数不受支持。");
            return;
        }
        int[] variants = ItemSummary.variants(items);
        for (int raw = 9; raw < 45; raw++) {
            int slot = MenuPage.storageSlot(raw);
            String pinned = data.pinnedMaterial(slot);
            boolean locked = data.lockedSlots().contains(slot);
            ItemStack item = items[slot];
            String material = empty(item) ? null : item.getType().name();
            var lore = new ArrayList<String>();
            lore.add("§f第 " + (slot + 1) + " 格" + (locked ? "   §c已锁定" : "   §a可移动"));
            if (pinned != null) lore.add("§6已绑定 " + pinned + (locked ? " §7（暂停）" : ""));
            lore.add(locked ? "§7左键解锁" : "§7左键锁定");
            if (pinned != null) lore.add("§7右键解除绑定");
            else if (material != null) {
                int old = data.pinnedSlot(material);
                lore.add(old < 0 ? "§7右键绑定此材质" : "§7右键从第 " + (old + 1) + " 格移入绑定");
            }
            Material pane = locked ? Material.RED_STAINED_GLASS_PANE
                    : pinned != null ? Material.ORANGE_STAINED_GLASS_PANE : Material.LIGHT_GRAY_STAINED_GLASS_PANE;
            page.button(raw, ItemSummary.cell(item, variants[slot], locked || pinned != null, pane, lore), click -> {
                if (click == ClickType.LEFT) data.toggleLock(slot);
                else if (pinned != null) data.togglePin(pinned, slot);
                else if (material != null) data.togglePin(material, slot);
                layout();
            });
        }
        page.button(47, icon(Material.IRON_TRAPDOOR, "§c解除所有锁定"), () ->
                confirm("解除所有锁定", data::clearLocks, this::layout));
        page.button(49, icon(Material.SPYGLASS, "§b预览当前布局"), () -> preview(false));
        page.button(51, icon(Material.SHEARS, "§c清空所有绑定"), () ->
                confirm("清空所有绑定", data::clearPins, this::layout));
        page.button(53, icon(Material.SUNFLOWER, "§e刷新背包"), this::layout);
        page.show(player);
    }

    private void stats() {
        MenuPage page = page("学习记录");
        boolean ready = data.ready(settings.learningThreshold());
        page.put(4, icon(Material.EXPERIENCE_BOTTLE, ready ? "§a已达到学习门槛" : "§e正在学习",
                "§7样本  §f" + data.samples() + " / " + settings.learningThreshold(), "§7手动整理和指定绑定随时可用"));
        int segments = ready ? 9 : (int) (9 * data.samples() / settings.learningThreshold());
        for (int i = 0; i < 9; i++) {
            page.put(9 + i, icon(i < segments ? Material.LIME_STAINED_GLASS_PANE : Material.GRAY_STAINED_GLASS_PANE,
                    "§a已学习 " + data.samples() + " 次", "§7下方为使用分数最高的七种物品"));
        }
        List<String> top = data.topMaterials(7);
        if (top.isEmpty()) page.put(31, icon(Material.PAPER, "§7还没有使用记录", "§7挖掘、战斗或使用物品后再来看看"));
        for (int i = 0; i < top.size(); i++) {
            String key = top.get(i);
            Material type = key.startsWith("LEGACY_") ? null : Material.getMaterial(key);
            boolean known = type != null && type.isItem() && !type.isAir();
            int favorite = 0;
            for (int slot = 1; slot < 36; slot++) {
                if (data.preference(key, slot) > data.preference(key, favorite)) favorite = slot;
            }
            int pinned = data.pinnedSlot(key);
            String position = data.preference(key, favorite) > 0 ? "第 " + (favorite + 1) + " 格" : "尚未确定";
            page.put(28 + i, icon(known ? type : Material.PAPER, known ? null : key,
                    "§b使用分数  " + data.usage(key), "§7常用位置  " + position,
                    pinned < 0 ? "§7未绑定" : "§6绑定位置  第 " + (pinned + 1) + " 格"));
        }
        page.button(49, icon(Material.LAVA_BUCKET, "§c重置学习记录", "§7保留绑定、锁定、模式和自动开关"), () ->
                confirm("重置学习记录", data::resetLearning, this::stats));
        page.show(player);
    }

    private void confirm(String action, Runnable commit, Runnable back) {
        MenuPage page = page("请确认");
        page.put(4, icon(Material.PAPER, "§e" + action, "§7此操作无法撤销，不会删除物品"));
        page.button(21, icon(Material.LIME_CONCRETE, "§a取消并返回"), back);
        page.button(23, icon(Material.RED_CONCRETE, "§c确认" + action), () -> {
            commit.run();
            back.run();
        });
        page.show(player);
    }

    public void report(InventoryService.Result result, boolean undo) {
        player.sendMessage(switch (result) {
            case CHANGED -> undo ? "§a已撤销上次整理。" : "§a已整理。§7" + settings.undoSeconds() + " 秒内可用 /optimize undo 撤销。";
            case UNCHANGED -> "§7背包已就位。";
            case BUSY -> "§7请在生存或冒险模式下关闭容器，放下光标物品并停止使用手中物品后再试。";
            case EXPIRED -> "§7没有可撤销的整理。";
            case STALE -> undo ? "§7背包物品已变化，无法安全撤销。" : "§7背包或方案已变化，请重新预览。";
            case LOCKED -> "§7撤销会影响当前手持格或锁定格，请先切换手持格或解除相应锁定。";
        });
    }
}
