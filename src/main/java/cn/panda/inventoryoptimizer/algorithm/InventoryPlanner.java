package cn.panda.inventoryoptimizer.algorithm;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Set;

/** 只计算槽位排列。实际物品（包括所有组件）始终由调用方保管。 */
public final class InventoryPlanner {
    static final int SIZE = 36;
    static final int HOTBAR = 9;
    private static final int NONE = -1;

    private InventoryPlanner() {}

    public enum Mode { SMART, CATEGORY, COMPACT }

    public record Stack(String material, int amount, boolean block, boolean edible) {
        public Stack(String material, int amount, boolean block) {
            this(material, amount, block, false);
        }
    }

    public interface Preferences {
        int usage(String material);
        int preference(String material, int slot);
        default String pinnedMaterial(int slot) { return null; }
    }

    public static int[] plan(Stack[] slots, Preferences preferences, Set<Integer> locked, boolean automatic) {
        return plan(slots, preferences, locked, automatic, Mode.SMART);
    }

    /**
     * 返回每个目标槽对应的源槽编号。空槽（null）也参与排列，不合并或拆分物品堆。
     * 仅处理 0..35，快捷栏可参与明确的偏好调位，但不参与常规排序。
     */
    public static int[] plan(Stack[] slots, Preferences preferences, Set<Integer> locked, boolean automatic, Mode mode) {
        if (slots.length != SIZE) {
            throw new IllegalArgumentException("Expected exactly 36 storage slots");
        }
        String[] claims = automatic || mode == Mode.SMART
                ? PreferenceMatcher.targets(slots, preferences, locked, automatic) : new String[SIZE];
        int[] incoming = new int[SIZE];
        Arrays.fill(incoming, NONE);
        for (int target = 0; target < SIZE; target++) {
            if (claims[target] != null) {
                incoming[target] = selectSource(target, claims, slots, locked);
            }
        }

        int[] result = closeChains(incoming, slots, automatic);
        if (!automatic) {
            sortStorage(result, incoming, slots, preferences, locked, mode);
        } else {
            // 只有明确绑定被阻断时，才在物品堆层面重试一次。
            for (int to = 0; to < SIZE; to++) {
                if (incoming[to] != NONE && incoming[to] != result[to]
                        && claims[to].equals(preferences.pinnedMaterial(to))) {
                    int[] retry = PreferenceMatcher.retryPins(slots, preferences, locked, claims, result);
                    return closeChains(retry, slots, true);
                }
            }
        }
        return result;
    }

    private static int[] closeChains(int[] incoming, Stack[] slots, boolean automatic) {
        boolean[] moving = new boolean[SIZE];
        for (int source : incoming) {
            if (source != NONE) moving[source] = true;
        }
        // 每种物品至多占一个偏好槽，因此移动关系只可能形成独立的链或环。
        // 环已是完整排列，链则需要把末端的物品（或空槽）送回起点。
        int[] result = new int[SIZE];
        Arrays.setAll(result, i -> incoming[i] == NONE ? i : incoming[i]);
        for (int end = 0; end < SIZE; end++) {
            if (moving[end] || incoming[end] == NONE) continue;
            // 自动整理不能挤走无关物品，整条链都保留原位。
            boolean blocked = automatic && slots[end] != null;
            int start = end;
            while (incoming[start] != NONE) {
                if (blocked) result[start] = start;
                start = incoming[start];
            }
            if (!blocked) result[start] = end;
        }
        return result;
    }

    /** 没有稳定偏好的拾取无需读取背包或创建延迟任务。 */
    public static boolean canAutoPlace(String material, Preferences preferences, Set<Integer> locked) {
        return PreferenceMatcher.canAutoPlace(material, preferences, locked);
    }

    private static int selectSource(int target, String[] claims, Stack[] slots, Set<Integer> locked) {
        int best = NONE;
        int bestPriority = -1;
        for (int i = 0; i < SIZE; i++) {
            if (slots[i] == null || locked.contains(i) || !slots[i].material().equals(claims[target])) continue;
            if (i == target) return i;
            // 有多堆同类物品时优先腾出其他物品想去的槽，尽量保留快捷栏。
            int priority = claims[i] != null ? 2 : i >= HOTBAR ? 1 : 0;
            if (priority > bestPriority || (priority == bestPriority && slots[i].amount() > slots[best].amount())) {
                best = i;
                bestPriority = priority;
            }
        }
        return best;
    }

    private static void sortStorage(int[] result, int[] incoming, Stack[] slots, Preferences preferences,
                                    Set<Integer> locked, Mode mode) {
        var sources = new ArrayList<Integer>();
        for (int i = HOTBAR; i < SIZE; i++) {
            if (!locked.contains(i) && incoming[i] == NONE) sources.add(result[i]);
        }

        // 稳定排序让紧凑模式只移动空格，同种同量物品始终保留相对次序。
        Comparator<Stack> order = switch (mode) {
            case COMPACT -> (a, b) -> 0;
            case CATEGORY -> Comparator.comparing(InventoryPlanner::category).thenComparing(BY_MATERIAL);
            case SMART -> Comparator.comparingInt((Stack stack) ->
                            Integer.numberOfLeadingZeros(Math.max(0, preferences.usage(stack.material()))))
                    .thenComparing(Stack::block).thenComparing(BY_MATERIAL);
        };
        sources.sort(Comparator.comparing(i -> slots[i], Comparator.nullsLast(order)));
        int next = 0;
        for (int i = HOTBAR; i < SIZE; i++) {
            if (!locked.contains(i) && incoming[i] == NONE) result[i] = sources.get(next++);
        }
    }

    private static final Comparator<Stack> BY_MATERIAL = Comparator
            .comparing((Stack stack) -> suffix(stack.material()))
            .thenComparing(Stack::material)
            .thenComparing(Comparator.comparingInt(Stack::amount).reversed());

    private static String suffix(String material) {
        return material.substring(material.lastIndexOf('_') + 1);
    }

    private enum Category { TOOL, COMBAT, ARMOR, FOOD, POTION, REDSTONE, BLOCK, OTHER }

    private static Category category(Stack stack) {
        if (stack.edible()) return Category.FOOD;
        String material = stack.material();
        return switch (material) {
            case "FLINT_AND_STEEL", "FISHING_ROD", "SPYGLASS", "COMPASS", "CLOCK" -> Category.TOOL;
            case "TOTEM_OF_UNDYING", "WIND_CHARGE" -> Category.COMBAT;
            case "CHORUS_FRUIT", "DRIED_KELP", "HONEY_BOTTLE", "MELON_SLICE", "PUMPKIN_PIE" -> Category.FOOD;
            case "REDSTONE_BLOCK", "TRIPWIRE_HOOK", "DAYLIGHT_DETECTOR" -> Category.REDSTONE;
            default -> switch (suffix(material)) {
                case "PICKAXE", "AXE", "HOE", "SHOVEL", "SHEARS", "BRUSH", "BUCKET" -> Category.TOOL;
                case "SWORD", "SPEAR", "TRIDENT", "BOW", "CROSSBOW", "SHIELD", "MACE", "ARROW" -> Category.COMBAT;
                case "HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS", "ELYTRA", "ARMOR" -> Category.ARMOR;
                case "BREAD", "APPLE", "CARROT", "POTATO", "BERRIES", "STEW", "BEEF", "CHICKEN", "MUTTON",
                     "PORKCHOP", "RABBIT", "COD", "SALMON", "BEETROOT", "COOKIE", "CAKE" -> Category.FOOD;
                case "POTION" -> Category.POTION;
                case "REDSTONE", "REPEATER", "COMPARATOR", "PISTON", "OBSERVER", "DISPENSER", "DROPPER", "HOPPER",
                     "LEVER", "BUTTON", "RAIL" -> Category.REDSTONE;
                default -> stack.block() ? Category.BLOCK : Category.OTHER;
            };
        };
    }
}
