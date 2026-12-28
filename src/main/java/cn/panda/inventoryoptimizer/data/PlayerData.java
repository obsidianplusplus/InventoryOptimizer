package cn.panda.inventoryoptimizer.data;

import cn.panda.inventoryoptimizer.algorithm.InventoryPlanner;
import cn.panda.inventoryoptimizer.algorithm.InventoryPlanner.Mode;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;

/** 玩家状态由主线程维护，异步保存只读取独立的快照。 */
public final class PlayerData implements InventoryPlanner.Preferences {
    static final int SLOT_COUNT = 36;
    private static final int DEFAULT_LEARNING_THRESHOLD = 40;
    private static final int USAGE_WINDOW = 256;
    private static final int PREFERENCE_LIMIT = 48;
    private static final Pattern MATERIAL = Pattern.compile("[A-Z][A-Z0-9_]*");

    private final UUID id;
    private final int learningThreshold;
    private final Map<String, Integer> usage = new HashMap<>();
    private final Map<String, int[]> preferences = new HashMap<>();
    private final Set<Integer> locks = new TreeSet<>();
    private final Map<Integer, String> pins = new TreeMap<>();
    private Mode mode = Mode.SMART;
    private long samples;
    private boolean complete;
    private Boolean automatic;
    private boolean available = true;
    private boolean dirty;

    public PlayerData(UUID id) {
        this(id, DEFAULT_LEARNING_THRESHOLD);
    }

    PlayerData(UUID id, int learningThreshold) {
        this.id = id;
        this.learningThreshold = learningThreshold;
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

    public List<String> topMaterials(int limit) {
        if (limit <= 0) return List.of();
        return usage.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry::getKey))
                .limit(limit)
                .map(Map.Entry::getKey)
                .toList();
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
        if (!available || slot < 0 || slot >= SLOT_COUNT || !validMaterial(material)) return;

        dirty = true;
        if (samples < Long.MAX_VALUE) samples++;
        updateCompletion();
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

    /** 只遗忘行为样本，手动设定的布局和开关保持不变。 */
    public void resetLearning() {
        if (!available || (samples == 0 && !complete && usage.isEmpty() && preferences.isEmpty())) return;
        usage.clear();
        preferences.clear();
        samples = 0;
        complete = false;
        dirty = true;
    }

    private void updateCompletion() {
        if (!complete && samples >= learningThreshold) {
            complete = true;
            dirty = true;
        }
    }

    /** 查看状态不会改变历史达标资格。只在载入档案和记录有效样本时更新。 */
    public boolean ready(int threshold) {
        return available && (complete || samples >= threshold);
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

    public Mode mode() {
        return mode;
    }

    public void setMode(Mode mode) {
        if (available && mode != null && this.mode != mode) {
            this.mode = mode;
            dirty = true;
        }
    }

    static boolean validMaterial(String type) {
        // 保留其他服务器版本的合法材质名，同时禁止 YAML 路径分隔符。
        return type != null && !type.equals("AIR") && MATERIAL.matcher(type).matches();
    }

    @Override
    public String pinnedMaterial(int slot) {
        return pins.get(slot);
    }

    public int pinnedSlot(String material) {
        for (var entry : pins.entrySet()) {
            if (entry.getValue().equals(material)) return entry.getKey();
        }
        return -1;
    }

    /** 同种材质只能指定一个位置。重复指定同一位置会取消绑定。 */
    public boolean togglePin(String material, int slot) {
        if (!available || slot < 0 || slot >= SLOT_COUNT || !validMaterial(material)) return false;
        dirty = true;
        int previous = pinnedSlot(material);
        if (previous >= 0) pins.remove(previous);
        if (previous == slot) return false;
        pins.put(slot, material);
        return true;
    }

    public void clearPins() {
        if (!available || pins.isEmpty()) return;
        pins.clear();
        dirty = true;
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

    public void clearLocks() {
        if (!available || locks.isEmpty()) return;
        locks.clear();
        dirty = true;
    }

    record Snapshot(UUID id, Map<String, Integer> usage, Map<String, int[]> preferences,
                    long samples, boolean complete, Boolean automatic, Set<Integer> locks,
                    Mode mode, Map<Integer, String> pins) {}

    PlayerData(Snapshot snapshot) {
        this(snapshot, DEFAULT_LEARNING_THRESHOLD);
    }

    PlayerData(Snapshot snapshot, int learningThreshold) {
        this(snapshot.id(), learningThreshold);
        usage.putAll(snapshot.usage());
        snapshot.preferences().forEach((type, counts) -> preferences.put(type, counts.clone()));
        samples = snapshot.samples();
        complete = snapshot.complete();
        automatic = snapshot.automatic();
        locks.addAll(snapshot.locks());
        mode = snapshot.mode();
        pins.putAll(snapshot.pins());
        updateCompletion();
    }

    Snapshot takeChanges() {
        if (!dirty) return null;
        Map<String, int[]> copy = new HashMap<>();
        preferences.forEach((type, counts) -> copy.put(type, counts.clone()));
        dirty = false;
        return new Snapshot(id, Map.copyOf(usage), copy, samples, complete, automatic, new TreeSet<>(locks),
                mode, new TreeMap<>(pins));
    }
}
