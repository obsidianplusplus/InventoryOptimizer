package cn.panda.inventoryoptimizer;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.ToIntFunction;

import static cn.panda.inventoryoptimizer.SlotMoves.SIZE;

/** 每名玩家的短期拾取记录。只保存事件物品的独立副本，不保留实时背包引用。 */
final class PickupBatch<T> {
    private final int delay;
    private final ToIntFunction<T> amount;
    private final BiPredicate<T, T> similar;
    private final boolean[] occupied = new boolean[SIZE];
    private final Map<Integer, T> confirmed = new HashMap<>();
    private final int[] previous = new int[SIZE];
    private T expected;
    private int age;
    private int due;

    PickupBatch(int delay, ToIntFunction<T> amount, BiPredicate<T, T> similar) {
        this.delay = delay;
        this.amount = amount;
        this.similar = similar;
    }

    /** 0 表示空位，-1 表示被其他物品占用，正数表示相似物品的数量。 */
    private int count(T item) {
        if (item == null || amount.applyAsInt(item) <= 0) return 0;
        return similar.test(expected, item) ? amount.applyAsInt(item) : -1;
    }

    void observe(T[] before, T copy) {
        // 同一刻可以发生多次拾取。下一次事件开始前，先核对上一次的入包结果。
        if (expected != null) confirm(before);
        else invalidateChanged(before);
        expected = copy;
        for (int i = 0; i < SIZE; i++) {
            previous[i] = count(before[i]);
            if (due == 0) occupied[i] = previous[i] != 0;
        }
        due = Math.min(age + delay, 3 * delay);
    }

    boolean needsConfirmation() {
        return expected != null;
    }

    void confirm(T[] after) {
        invalidateChanged(after);
        T eventItem = expected;
        int source = -1;
        for (int i = 0; i < SIZE; i++) {
            int now = count(after[i]);
            if (now == previous[i] || (now <= 0 && previous[i] <= 0)) continue;
            // 唯一允许的变化是一格从空变成数量、材质、组件均吻合的整堆。
            if (source != -1 || previous[i] != 0 || occupied[i] || now != amount.applyAsInt(eventItem)) {
                source = -1;
                break;
            }
            source = i;
        }
        expected = null;
        if (source >= 0) confirmed.put(source, eventItem);
    }

    // 一旦发现已确认的堆消失或变化，即便之后有相同奖励填回该格，也不能沿用旧记录。
    private void invalidateChanged(T[] items) {
        confirmed.entrySet().removeIf(entry -> !matches(entry.getValue(), items[entry.getKey()]));
    }

    private boolean matches(T verified, T current) {
        return verified != null && current != null && amount.applyAsInt(verified) == amount.applyAsInt(current)
                && similar.test(verified, current);
    }

    boolean hasCandidates() {
        return !confirmed.isEmpty();
    }

    boolean tick() {
        return ++age >= due;
    }

    /** 生成方案时再核对一次。其他非空格即使材质相同也不允许作为来源。 */
    boolean protectedSlot(int slot, T current) {
        if (occupied[slot]) return true;
        if (current == null || amount.applyAsInt(current) <= 0) return false;
        return !matches(confirmed.get(slot), current);
    }
}
