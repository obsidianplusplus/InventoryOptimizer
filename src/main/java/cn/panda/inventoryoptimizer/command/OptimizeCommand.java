package cn.panda.inventoryoptimizer.command;

import cn.panda.inventoryoptimizer.InventoryService;
import cn.panda.inventoryoptimizer.Settings;
import cn.panda.inventoryoptimizer.data.DataManager;
import cn.panda.inventoryoptimizer.data.PlayerData;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

public final class OptimizeCommand implements TabExecutor {
    private static final List<String> OPTIONS = List.of("all", "auto", "lock", "status", "undo", "help");
    private final DataManager profiles;
    private final InventoryService inventory;
    private final Settings settings;

    public OptimizeCommand(DataManager profiles, InventoryService inventory, Settings settings) {
        this.profiles = profiles;
        this.inventory = inventory;
        this.settings = settings;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("请在游戏中使用此命令。");
            return true;
        }
        PlayerData data = profiles.get(player.getUniqueId());
        if (!data.available()) {
            player.sendMessage("§c无法读取背包偏好，已暂停整理。请联系管理员检查存档。");
            return true;
        }
        String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (args.length > 2 || (args.length == 2 && !action.equals("auto") && !action.equals("lock"))) {
            help(player);
            return true;
        }
        switch (action) {
            case "", "all" -> report(player, inventory.optimize(player, action.equals("all")), false);
            case "undo" -> report(player, inventory.undo(player), true);
            case "status" -> status(player, data);
            case "auto" -> {
                if (args.length == 1) {
                    status(player, data);
                } else if (args[1].equalsIgnoreCase("on") || args[1].equalsIgnoreCase("off")) {
                    inventory.cancelPending(player.getUniqueId());
                    data.setAutomatic(args[1].equalsIgnoreCase("on"));
                    status(player, data);
                } else {
                    player.sendMessage("§7用法 /optimize auto on 或 /optimize auto off");
                }
            }
            case "lock" -> {
                int slot = player.getInventory().getHeldItemSlot();
                if (args.length == 2) {
                    if (!args[1].matches("[1-9]|[12][0-9]|3[0-6]")) {
                        player.sendMessage("§7请输入格号 1–36。快捷栏为 1–9，主背包从左上角开始为 10–36。");
                        break;
                    }
                    slot = Integer.parseInt(args[1]) - 1;
                }
                inventory.cancelPending(player.getUniqueId());
                player.sendMessage("§a已" + (data.toggleLock(slot) ? "锁定" : "解锁") + "第 " + (slot + 1) + " 格。");
            }
            default -> help(player);
        }
        return true;
    }

    private void status(Player player, PlayerData data) {
        String locks = data.lockedSlots().stream().map(i -> Integer.toString(i + 1)).collect(Collectors.joining(", "));
        String state = !data.automatic(settings.automaticByDefault()) ? "关闭"
                : data.ready(settings.learningThreshold()) ? "开启" : "学习中";
        player.sendMessage("§a自动归位 " + state + " §7· 已学习 " + data.samples() + " 次 · 启用门槛 "
                + settings.learningThreshold() + " 次\n§7手动锁定 " + (locks.isEmpty() ? "无" : locks));
    }

    private void report(Player player, InventoryService.Result result, boolean undo) {
        player.sendMessage(switch (result) {
            case CHANGED -> undo ? "§a已撤销上次整理。" : "§a已整理。§7" + settings.undoSeconds() + " 秒内可用 /optimize undo 撤销。";
            case UNCHANGED -> "§7背包已就位。";
            case BUSY -> "§7请在生存或冒险模式下关闭容器，放下光标物品并停止使用手中物品后再试。";
            case EXPIRED -> "§7没有可撤销的整理。";
            case STALE -> "§7背包物品已变化，无法安全撤销。";
            case LOCKED -> "§7撤销会影响当前手持格或锁定格，请先切换手持格或解除相应锁定。";
        });
    }

    private static void help(Player player) {
        player.sendMessage("§a/optimize §7整理主背包；加 all 可按习惯调整快捷栏。\n"
                + "§a/optimize lock [1-36] §7锁定或解锁一格，省略格号时使用当前手持格。\n"
                + "§a/optimize auto on|off §7开关拾取归位。\n"
                + "§a/optimize status §7查看偏好。 §a/optimize undo §7撤销上次整理。");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 0 || args.length > 2) return List.of();
        List<String> options = args.length == 1 ? OPTIONS : switch (args[0].toLowerCase(Locale.ROOT)) {
            case "auto" -> List.of("on", "off");
            case "lock" -> IntStream.rangeClosed(1, 36).mapToObj(Integer::toString).toList();
            default -> List.of();
        };
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(option -> option.startsWith(prefix)).toList();
    }
}
