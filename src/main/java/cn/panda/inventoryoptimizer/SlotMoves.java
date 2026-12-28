package cn.panda.inventoryoptimizer;

import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;

/** 写入前验证整个排列，空格也必须一一对应。 */
final class SlotMoves {
    static final int SIZE = 36;
    private SlotMoves() {}

    static int[] inverse(int[] plan, Set<Integer> locked) {
        if (plan.length != SIZE) throw new IllegalArgumentException("Unexpected storage size");
        int[] inverse = new int[SIZE];
        Arrays.fill(inverse, -1);
        for (int to = 0; to < SIZE; to++) {
            int from = plan[to];
            if (from < 0 || from >= SIZE || inverse[from] != -1 || (from != to && locked.contains(to))) {
                throw new IllegalArgumentException("Invalid inventory permutation");
            }
            inverse[from] = to;
        }
        return inverse;
    }

    static boolean changes(Object[] before, int[] plan, int to) {
        return plan[to] != to && !Objects.equals(before[to], before[plan[to]]);
    }

    /** 调用方传入独立副本，避免覆盖源槽后继续使用其对象。等价内容间的交换无需发包。 */
    static <T> void write(T[] before, int[] plan, BiConsumer<Integer, T> setter) {
        int to = 0;
        try {
            for (; to < SIZE; to++) {
                if (changes(before, plan, to)) {
                    setter.accept(to, before[plan[to]]);
                }
            }
        } catch (RuntimeException failure) {
            for (int i = to; i >= 0; i--) {
                if (!changes(before, plan, i)) continue;
                try {
                    setter.accept(i, before[i]);
                } catch (RuntimeException rollback) {
                    if (rollback != failure) failure.addSuppressed(rollback);
                }
            }
            throw failure;
        }
    }
}
