package cn.panda.inventoryoptimizer;

import org.bukkit.configuration.file.FileConfiguration;

public record Settings(int learningThreshold, boolean automaticByDefault, int delayTicks,
                       int cooldownSeconds, int undoSeconds, int saveSeconds) {
    public static Settings read(FileConfiguration config) {
        return new Settings(
                Math.clamp(config.getInt("learning_threshold", 40), 1, 1_000_000),
                config.getBoolean("auto.enabled-by-default", true),
                Math.clamp(config.getInt("auto.delay-ticks", 40), 10, 1200),
                Math.clamp(config.getInt("auto.cooldown-seconds", 15), 1, 3600),
                Math.clamp(config.getInt("undo-seconds", 60), 1, 600),
                Math.clamp(config.getInt("save-interval-seconds", 60), 10, 3600));
    }
}
