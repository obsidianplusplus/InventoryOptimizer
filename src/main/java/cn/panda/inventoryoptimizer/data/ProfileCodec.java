package cn.panda.inventoryoptimizer.data;

import cn.panda.inventoryoptimizer.algorithm.InventoryPlanner.Mode;
import cn.panda.inventoryoptimizer.data.PlayerData.Snapshot;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.Reader;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static cn.panda.inventoryoptimizer.data.PlayerData.SLOT_COUNT;

/** 先校验整个档案，再交付可写快照。仅在字段完全缺失时迁移旧档。 */
final class ProfileCodec {
    private static final Set<String> FIELDS = Set.of("samples", "learningComplete", "automatic", "lockedSlots",
            "mode", "pins", "itemUsage", "slotPreference");
    private static final Pattern SLOT_KEY = Pattern.compile("0|[1-9][0-9]?");

    private ProfileCodec() {}

    static String encode(Snapshot snapshot) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("samples", snapshot.samples());
        yaml.set("learningComplete", snapshot.complete());
        yaml.set("automatic", snapshot.automatic());
        yaml.set("lockedSlots", List.copyOf(snapshot.locks()));
        yaml.set("mode", snapshot.mode().name());
        snapshot.pins().forEach((slot, type) -> yaml.set("pins." + type, slot));
        snapshot.usage().forEach((type, count) -> yaml.set("itemUsage." + type, count));
        snapshot.preferences().forEach((type, counts) -> {
            for (int i = 0; i < counts.length; i++) {
                if (counts[i] > 0) yaml.set("slotPreference." + type + "." + i, counts[i]);
            }
        });
        return yaml.saveToString();
    }

    static Snapshot decode(UUID id, Reader reader) {
        Map<?, ?> root = section(StrictYaml.load(reader), "根节点");
        for (Object key : root.keySet()) {
            if (!(key instanceof String name) || !FIELDS.contains(name)) throw invalid(String.valueOf(key));
        }

        Map<String, Integer> usage = new HashMap<>();
        optionalSection(root, "itemUsage").forEach((key, value) -> {
            String type = material(key, "itemUsage");
            int count = (int) number(value, "itemUsage." + type, Integer.MAX_VALUE);
            if (count > 0) usage.put(type, count);
        });

        Map<String, int[]> preferences = new HashMap<>();
        optionalSection(root, "slotPreference").forEach((key, value) -> {
            String type = material(key, "slotPreference");
            String path = "slotPreference." + type;
            int[] counts = new int[SLOT_COUNT];
            boolean[] seen = new boolean[SLOT_COUNT];
            section(value, path).forEach((slot, score) -> {
                String field = path + "." + slot;
                // Bukkit 旧档使用带引号的十进制下标。数字 9 与字符串 '9' 不能同时出现。
                Object raw = slot instanceof String text && SLOT_KEY.matcher(text).matches() ? Integer.parseInt(text) : slot;
                int index = (int) number(raw, field, SLOT_COUNT - 1);
                if (seen[index]) throw invalid(field);
                seen[index] = true;
                counts[index] = (int) number(score, field, Integer.MAX_VALUE);
            });
            preferences.put(type, counts);
        });

        Set<Integer> locks = new HashSet<>();
        if (root.containsKey("lockedSlots")) {
            if (!(root.get("lockedSlots") instanceof List<?> entries)) throw invalid("lockedSlots");
            for (int i = 0; i < entries.size(); i++) {
                String path = "lockedSlots[" + i + "]";
                if (!locks.add((int) number(entries.get(i), path, SLOT_COUNT - 1))) throw invalid(path);
            }
        }

        Map<Integer, String> pins = new HashMap<>();
        optionalSection(root, "pins").forEach((key, value) -> {
            String type = material(key, "pins");
            String field = "pins." + type;
            int slot = (int) number(value, field, SLOT_COUNT - 1);
            if (pins.put(slot, type) != null) throw invalid(field);
        });

        Mode mode = Mode.SMART;
        if (root.containsKey("mode")) {
            if (!(root.get("mode") instanceof String name)) throw invalid("mode");
            try {
                mode = Mode.valueOf(name);
            } catch (IllegalArgumentException ex) {
                throw invalid("mode");
            }
        }
        long samples = root.containsKey("samples") ? number(root.get("samples"), "samples", Long.MAX_VALUE)
                : usage.values().stream().mapToLong(Integer::longValue).sum();
        boolean complete = root.containsKey("learningComplete") && flag(root, "learningComplete");
        Boolean automatic = root.containsKey("automatic") ? flag(root, "automatic") : null;
        return new Snapshot(id, usage, preferences, samples, complete, automatic, locks, mode, pins);
    }

    private static Map<?, ?> optionalSection(Map<?, ?> root, String key) {
        return root.containsKey(key) ? section(root.get(key), key) : Map.of();
    }

    private static Map<?, ?> section(Object value, String path) {
        if (value instanceof Map<?, ?> map) return map;
        throw invalid(path);
    }

    private static String material(Object key, String path) {
        if (key instanceof String type && PlayerData.validMaterial(type)) return type;
        throw invalid(path + "." + key);
    }

    private static long number(Object raw, String path, long max) {
        if (!(raw instanceof Integer || raw instanceof Long)) throw invalid(path);
        long value = ((Number) raw).longValue();
        if (value < 0 || value > max) throw invalid(path);
        return value;
    }

    private static boolean flag(Map<?, ?> root, String key) {
        if (root.get(key) instanceof Boolean value) return value;
        throw invalid(key);
    }

    private static IllegalArgumentException invalid(String path) {
        return new IllegalArgumentException("玩家数据字段无效或重复 " + path);
    }
}
