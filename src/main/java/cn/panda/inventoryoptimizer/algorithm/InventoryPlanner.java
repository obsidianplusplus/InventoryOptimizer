package cn.panda.inventoryoptimizer.algorithm;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;

/** 只计算槽位排列。实际物品（包括所有组件）始终由调用方保管。 */
public final class InventoryPlanner {
    private static final int SIZE = 36;
    private static final int HOTBAR = 9;
    private static final int NONE = -1;

    private InventoryPlanner() {}

    public record Stack(String material, int amount, boolean block) {}

    public interface Preferences {
        int usage(String material);
        int preference(String material, int slot);
    }

    private record Claim(String material, int target, double score) {}

    /**
     * 返回每个目标槽对应的源槽编号。空槽（null）也参与排列，不合并或拆分物品堆。
     * 仅处理 0..35，快捷栏可参与明确的偏好调位，但不参与常规排序。
     */
    public static int[] plan(Stack[] slots, Preferences preferences, Set<Integer> locked, boolean automatic) {
        if (slots.length != SIZE) {
            throw new IllegalArgumentException("Expected exactly 36 storage slots");
        }
        Claim[] claims = findClaims(slots, preferences, locked, automatic);
        int[] incoming = new int[SIZE];
        Arrays.fill(incoming, NONE);
        boolean[] moving = new boolean[SIZE];
        for (int target = 0; target < SIZE; target++) {
            if (claims[target] != null) {
                int source = selectSource(claims[target], claims, slots, locked);
                incoming[target] = source;
                moving[source] = true;
            }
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
        if (!automatic) {
            sortStorage(result, incoming, slots, preferences, locked);
        }
        return result;
    }

    /** 没有稳定偏好的拾取无需读取背包或创建延迟任务。 */
    public static boolean canAutoPlace(String material, Preferences preferences, Set<Integer> locked) {
        Claim claim = preference(material, preferences, true);
        return claim != null && claim.target() >= HOTBAR && !locked.contains(claim.target());
    }

    private static Claim preference(String material, Preferences preferences, boolean automatic) {
        int peak = 0;
        int target = 0;
        long total = 0;
        for (int slot = 0; slot < SIZE; slot++) {
            int points = Math.max(0, preferences.preference(material, slot));
            total += points;
            if (points > peak) {
                peak = points;
                target = slot;
            }
        }
        // 手动需要过半，自动需要至少 2/3。首选槽锁定时不退回次选槽。
        boolean reliable = automatic
                ? peak >= 6 && peak * 3L >= total * 2
                : peak >= 3 && peak * 2L > total;
        return reliable ? new Claim(material, target, (double) peak * peak / total) : null;
    }

    private static Claim[] findClaims(Stack[] slots, Preferences preferences, Set<Integer> locked, boolean automatic) {
        Claim[] claims = new Claim[SIZE];
        Set<String> seen = new HashSet<>();
        for (int source = 0; source < SIZE; source++) {
            Stack stack = slots[source];
            if (stack == null || locked.contains(source) || !seen.add(stack.material())) continue;
            Claim claim = preference(stack.material(), preferences, automatic);
            if (claim == null || locked.contains(claim.target())) continue;

            // 同槽冲突按支持度 × 集中度比较。分数相同时保留原位，否则按名称稳定决胜。
            int target = claim.target();
            Claim old = claims[target];
            if (old == null || claim.score() > old.score()
                    || (claim.score() == old.score() && winsTie(claim.material(), old.material(), slots[target]))) {
                claims[target] = claim;
            }
        }
        return claims;
    }

    private static boolean winsTie(String candidate, String previous, Stack occupant) {
        if (occupant != null) {
            if (occupant.material().equals(previous)) return false;
            if (occupant.material().equals(candidate)) return true;
        }
        return candidate.compareTo(previous) < 0;
    }

    private static int selectSource(Claim claim, Claim[] claims, Stack[] slots, Set<Integer> locked) {
        int best = NONE;
        int bestPriority = -1;
        for (int i = 0; i < SIZE; i++) {
            if (slots[i] == null || locked.contains(i) || !slots[i].material().equals(claim.material())) continue;
            if (i == claim.target()) return i;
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
                                    Set<Integer> locked) {
        var sources = new ArrayList<Integer>();
        for (int i = HOTBAR; i < SIZE; i++) {
            if (!locked.contains(i) && incoming[i] == NONE) sources.add(result[i]);
        }

        // 粗分使用频率，避免计数相近的物品反复换位。按名称后缀聚合同系列（如各种木板）。
        Comparator<Stack> order = Comparator
                .comparingInt((Stack stack) -> Integer.numberOfLeadingZeros(Math.max(0, preferences.usage(stack.material()))))
                .thenComparing(Stack::block)
                .thenComparing(stack -> stack.material().substring(stack.material().lastIndexOf('_') + 1))
                .thenComparing(Stack::material)
                .thenComparing(Comparator.comparingInt(Stack::amount).reversed());
        sources.sort(Comparator.comparing(i -> slots[i], Comparator.nullsLast(order)));
        int next = 0;
        for (int i = HOTBAR; i < SIZE; i++) {
            if (!locked.contains(i) && incoming[i] == NONE) result[i] = sources.get(next++);
        }
    }
}
