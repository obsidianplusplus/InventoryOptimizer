package cn.panda.inventoryoptimizer;

import cn.panda.inventoryoptimizer.data.StrictYaml;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Consumer;

public record Settings(int learningThreshold, boolean automaticByDefault, int delayTicks,
                       int cooldownSeconds, int undoSeconds, int saveSeconds) {
    static Settings read(Path path, Consumer<String> warn) throws IOException {
        // 直接解析原始配置，避免 Bukkit 用内置默认值掩盖损坏的文件或字段。
        try (var reader = Files.newBufferedReader(path)) {
            if (!(StrictYaml.load(reader) instanceof Map<?, ?> root)) {
                throw new IllegalArgumentException("config.yml 的根节点必须是映射");
            }
            Map<?, ?> auto = Map.of();
            boolean enabled = true;
            if (root.containsKey("auto")) {
                if (root.get("auto") instanceof Map<?, ?> section) {
                    auto = section;
                    if (auto.containsKey("enabled-by-default")) {
                        if (auto.get("enabled-by-default") instanceof Boolean flag) {
                            enabled = flag;
                        } else {
                            warn.accept("auto.enabled-by-default 必须是布尔值，已采用 false");
                            enabled = false;
                        }
                    }
                } else {
                    warn.accept("auto 必须是映射，已采用 enabled-by-default=false、delay-ticks=40、cooldown-seconds=15");
                    enabled = false;
                }
            }
            return new Settings(
                    integer(root, "learning_threshold", 40, 1, 1_000_000, warn),
                    enabled,
                    integer(auto, "auto.delay-ticks", 40, 10, 1200, warn),
                    integer(auto, "auto.cooldown-seconds", 15, 1, 3600, warn),
                    integer(root, "undo-seconds", 60, 1, 600, warn),
                    integer(root, "save-interval-seconds", 60, 10, 3600, warn));
        }
    }

    private static int integer(Map<?, ?> section, String name, int fallback, int min, int max, Consumer<String> warn) {
        String key = name.substring(name.lastIndexOf('.') + 1);
        if (!section.containsKey(key)) return fallback;
        Object raw = section.get(key);
        if (raw instanceof Integer || raw instanceof Long || raw instanceof BigInteger) {
            BigInteger value = new BigInteger(raw.toString());
            int bounded = value.max(BigInteger.valueOf(min)).min(BigInteger.valueOf(max)).intValueExact();
            if (!value.equals(BigInteger.valueOf(bounded))) {
                warn.accept(name + " 超出范围 " + min + "–" + max + "，已采用 " + bounded);
            }
            return bounded;
        }
        warn.accept(name + " 必须是整数，已采用 " + fallback);
        return fallback;
    }
}
