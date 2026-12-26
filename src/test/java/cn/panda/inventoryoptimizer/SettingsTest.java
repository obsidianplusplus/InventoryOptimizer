package cn.panda.inventoryoptimizer;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SettingsTest {
    @Test
    void legacyThresholdAndSafeDefaultsWorkWithOldConfiguration() {
        var yaml = new YamlConfiguration();
        yaml.set("learning_threshold", 200);
        yaml.set("genetic_algorithm.population_size", 0);
        assertEquals(new Settings(200, true, 40, 15, 60, 60), Settings.read(yaml));
    }

    @Test
    void boundsIntervalsAndDisablesAutoByDefaultWhenConfigured() {
        var yaml = new YamlConfiguration();
        yaml.set("learning_threshold", -1);
        yaml.set("auto.enabled-by-default", false);
        yaml.set("auto.delay-ticks", -1);
        yaml.set("auto.cooldown-seconds", -5);
        yaml.set("undo-seconds", 1000);
        yaml.set("save-interval-seconds", 0);
        assertEquals(new Settings(1, false, 10, 1, 600, 10), Settings.read(yaml));
    }
}
