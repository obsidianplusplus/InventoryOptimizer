package cn.panda.inventoryoptimizer.algorithm;

import cn.panda.inventoryoptimizer.algorithm.InventoryPlanner.Preferences;
import cn.panda.inventoryoptimizer.algorithm.InventoryPlanner.Stack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;

import static cn.panda.inventoryoptimizer.algorithm.InventoryPlanner.HOTBAR;
import static cn.panda.inventoryoptimizer.algorithm.InventoryPlanner.SIZE;

/** 每种材质至多申请一个位置。先分配玩家指定的位置，再全局求解其余偏好冲突。 */
final class PreferenceMatcher {
    private PreferenceMatcher() {}

    private record Evidence(int primary, int peak, long total) {
        boolean reliable(boolean automatic) {
            return automatic ? peak >= 6 && peak * 3L >= total * 2 : peak >= 3 && peak * 2L > total;
        }
    }

    private static Evidence evidence(String material, Preferences preferences) {
        int peak = 0;
        int primary = 0;
        long total = 0;
        for (int slot = 0; slot < SIZE; slot++) {
            int points = Math.max(0, preferences.preference(material, slot));
            total += points;
            if (points > peak) {
                peak = points;
                primary = slot;
            }
        }
        return new Evidence(primary, peak, total);
    }

    static boolean canAutoPlace(String material, Preferences preferences, Set<Integer> locked) {
        return autoTarget(material, preferences, locked) >= HOTBAR;
    }

    private static int autoTarget(String material, Preferences preferences, Set<Integer> locked) {
        for (int i = 0; i < SIZE; i++) {
            if (material.equals(preferences.pinnedMaterial(i))) return locked.contains(i) ? -1 : i;
        }
        Evidence usage = evidence(material, preferences);
        return usage.reliable(true) && !locked.contains(usage.primary()) ? usage.primary() : -1;
    }

    static String[] targets(Stack[] slots, Preferences preferences, Set<Integer> locked, boolean automatic) {
        String[] claims = new String[SIZE];
        var materials = new TreeSet<String>(); // 名称顺序保证同分时不依赖背包的初始顺序。
        for (int i = 0; i < SIZE; i++) {
            if (slots[i] != null && !locked.contains(i)) materials.add(slots[i].material());
        }
        for (int i = 0; i < SIZE; i++) {
            String pin = preferences.pinnedMaterial(i);
            if (pin != null && materials.remove(pin) && !locked.contains(i)) claims[i] = pin;
        }

        var rows = new ArrayList<String>();
        long[][] weights = new long[materials.size()][];
        for (String material : materials) {
            Evidence usage = evidence(material, preferences);
            int primary = usage.primary();
            if (locked.contains(primary) || !usage.reliable(automatic)) continue;
            long[] scores = new long[SIZE];
            for (int to = 0; to < SIZE; to++) {
                if (claims[to] != null || locked.contains(to)) continue;
                int points = usage.peak();
                if (to != primary) {
                    // 仅手动整理主背包时，允许明确的次选格参与竞争，绝不猜测快捷栏位置。
                    if (automatic || primary < HOTBAR || to < HOTBAR) continue;
                    points = preferences.preference(material, to);
                    if (points < 3 || points * 4L < usage.total()) continue;
                }
                // 支持度 × 集中度。保留原位只用于打破同分，不会抵消任意一单位的总分差。
                long weight = Math.round((double) points * points / usage.total() * 1_000_000);
                boolean keep = slots[to] != null && material.equals(slots[to].material());
                scores[to] = weight * (SIZE + 1) + (keep ? 1 : 0);
            }
            weights[rows.size()] = scores;
            rows.add(material);
        }

        if (!rows.isEmpty()) {
            int[] targets = maximize(weights, rows.size());
            for (int row = 0; row < rows.size(); row++) {
                int to = targets[row];
                if (weights[row][to] > 0) claims[to] = rows.get(row);
            }
        }
        return claims;
    }

    /**
     * 自动归位的每堆物品只允许留在原位或前往唯一合格目标。无偏好的物品也占一行，
     * 只有原位可选，这样求解时就能排除被它堵住的交换链。空格由调用方补回。
     */
    static int[] retryPins(Stack[] slots, Preferences preferences, Set<Integer> locked,
                           String[] claims, int[] first) {
        // 每一级的单次奖励都大于全部低级奖励之和，最低一级为保留首轮物品堆的 1 分。
        final long keepClaim = SIZE + 1L;
        final long addPin = keepClaim * keepClaim;
        final long keepPin = addPin * keepClaim;
        int[] sources = new int[SIZE];
        long[][] weights = new long[SIZE][];
        int rows = 0;
        for (int from = 0; from < SIZE; from++) {
            if (slots[from] == null || locked.contains(from)) continue;
            String material = slots[from].material();
            int to = autoTarget(material, preferences, locked);
            long[] scores = new long[SIZE];
            // 全部留在原位总是可行。任意禁用边的代价超过所有行可获得的奖励总和。
            Arrays.fill(scores, -keepPin * keepClaim);
            scores[from] = first[from] == from ? 1 : 0;
            String pin = to < 0 ? null : preferences.pinnedMaterial(to);
            boolean reserved = pin != null && pin.equals(claims[to]);
            if (to >= 0 && (!reserved || material.equals(pin))) {
                scores[to] = first[to] == from ? 1 : 0;
                if (material.equals(claims[to])) scores[to] += keepClaim;
                if (material.equals(pin)) {
                    Stack previous = slots[first[to]];
                    scores[to] += previous != null && material.equals(previous.material()) ? keepPin : addPin;
                }
            }
            sources[rows] = from;
            weights[rows++] = scores;
        }

        int[] targets = maximize(weights, rows);
        int[] incoming = new int[SIZE];
        Arrays.fill(incoming, -1);
        boolean improved = false;
        for (int row = 0; row < rows; row++) {
            int to = targets[row];
            incoming[to] = sources[row];
            long reward = weights[row][to];
            if (reward >= addPin && reward < keepPin) improved = true;
        }
        return improved ? incoming : first;
    }

    /**
     * 匈牙利算法，最多 36 行、36 列。权重取负后求最小费用。
     * 材质匹配以零分边补齐。物品堆重试则允许原位，禁用边给定负权。
     */
    static int[] maximize(long[][] weights, int rows) {
        int cols = weights[0].length;
        long[] u = new long[rows + 1], v = new long[cols + 1];
        int[] owner = new int[cols + 1], previous = new int[cols + 1];
        long[] slack = new long[cols + 1];
        boolean[] used = new boolean[cols + 1];
        for (int row = 1; row <= rows; row++) {
            Arrays.fill(slack, Long.MAX_VALUE);
            Arrays.fill(used, false);
            owner[0] = row;
            int col = 0;
            do {
                used[col] = true;
                int current = owner[col];
                long delta = Long.MAX_VALUE;
                int next = 0;
                for (int j = 1; j <= cols; j++) {
                    if (used[j]) continue;
                    long cost = -weights[current - 1][j - 1] - u[current] - v[j];
                    if (cost < slack[j]) {
                        slack[j] = cost;
                        previous[j] = col;
                    }
                    if (slack[j] < delta) {
                        delta = slack[j];
                        next = j;
                    }
                }
                for (int j = 0; j <= cols; j++) {
                    if (used[j]) {
                        u[owner[j]] += delta;
                        v[j] -= delta;
                    } else {
                        slack[j] -= delta;
                    }
                }
                col = next;
            } while (owner[col] != 0);
            // 沿增广路径把前面已分配的材质调整到更合适的位置。
            do {
                int parent = previous[col];
                owner[col] = owner[parent];
                col = parent;
            } while (col != 0);
        }
        int[] targets = new int[rows];
        for (int col = 1; col <= cols; col++) {
            if (owner[col] != 0) targets[owner[col] - 1] = col - 1;
        }
        return targets;
    }
}
