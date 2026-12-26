package cn.panda.inventoryoptimizer.data;

import cn.panda.inventoryoptimizer.algorithm.InventoryPlanner;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/** 玩家状态由主线程维护，异步保存只读取独立的快照。 */
public final class PlayerData implements InventoryPlanner.Preferences {
    static final int SLOT_COUNT = 36;
    private static final int USAGE_WINDOW = 256;
    private static final int PREFERENCE_LIMIT = 48;

    private final UUID id;
    private final Map<String, Integer> usage = new HashMap<>();
    private final Map<String, int[]> preferences = new HashMap<>();
    private final Set<Integer> locks = new TreeSet<>();
    private long samples;
    private boolean complete;
    private Boolean automatic;
    private boolean available = true;
    private boolean dirty;

    public PlayerData(UUID id) {
        this.id = id;
    }

    static PlayerData unavailable(UUID id) {
        PlayerData data = new PlayerData(id);
        data.available = false;
        return data;
    }

    public boolean available() {
        return available;
    }

    @Override
    public int usage(String material) {
        return usage.getOrDefault(material, 0);
    }

    @Override
    public int preference(String material, int slot) {
        int[] counts = preferences.get(material);
        return counts == null || slot < 0 || slot >= SLOT_COUNT ? 0 : counts[slot];
    }

    public void recordUse(String material, int slot) {
        learn(material, slot, false);
    }

    public void recordPlacement(String material, int slot) {
        learn(material, slot, true);
    }

    private void learn(String material, int slot, boolean placement) {
        if (!available || slot < 0 || slot >= SLOT_COUNT || material == null
                || material.isBlank() || material.equals("AIR")) return;

        dirty = true;
        if (samples < Long.MAX_VALUE) samples++;
        if (samples % USAGE_WINDOW == 0) {
            usage.replaceAll((type, count) -> count / 2);
            usage.values().removeIf(count -> count == 0);
        }
        if (!placement && usage(material) < Integer.MAX_VALUE) {
            usage.merge(material, 1, Integer::sum);
        }

        // 各材质的位置偏好独立衰减，连续使用石头不会冲淡工具的常用位置。
        int[] counts = preferences.computeIfAbsent(material, key -> new int[SLOT_COUNT]);
        long total = 0;
        for (int count : counts) total += count;
        while (total >= PREFERENCE_LIMIT) {
            total = 0;
            for (int i = 0; i < counts.length; i++) {
                counts[i] /= 2;
                total += counts[i];
            }
        }
        counts[slot] += placement ? 3 : 1;
    }

    public long samples() {
        return samples;
    }

    public boolean ready(int threshold) {
        if (available && !complete && samples >= threshold) {
            complete = true;
            dirty = true;
        }
        return complete;
    }

    public boolean automatic(boolean defaultValue) {
        return available && (automatic == null ? defaultValue : automatic);
    }

    public void setAutomatic(boolean enabled) {
        if (available && (automatic == null || automatic != enabled)) {
            automatic = enabled;
            dirty = true;
        }
    }

    public Set<Integer> lockedSlots() {
        return Collections.unmodifiableSet(locks);
    }

    public boolean toggleLock(int slot) {
        if (!available || slot < 0 || slot >= SLOT_COUNT) return false;
        dirty = true;
        if (locks.add(slot)) return true;
        locks.remove(slot);
        return false;
    }

    record Snapshot(UUID id, Map<String, Integer> usage, Map<String, int[]> preferences,
                    long samples, boolean complete, Boolean automatic, Set<Integer> locks) {}

    PlayerData(Snapshot snapshot) {
        this(snapshot.id());
        usage.putAll(snapshot.usage());
        snapshot.preferences().forEach((type, counts) -> preferences.put(type, counts.clone()));
        samples = snapshot.samples();
        complete = snapshot.complete();
        automatic = snapshot.automatic();
        locks.addAll(snapshot.locks());
    }

    Snapshot takeChanges() {
        if (!dirty) return null;
        Map<String, int[]> copy = new HashMap<>();
        preferences.forEach((type, counts) -> copy.put(type, counts.clone()));
        dirty = false;
        return new Snapshot(id, Map.copyOf(usage), copy, samples, complete, automatic, new TreeSet<>(locks));
    }
}
