package cn.panda.inventoryoptimizer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SettingsTest {
    @TempDir Path dir;
    private final List<String> warnings = new ArrayList<>();

    private Settings parse(String yaml) throws IOException {
        return Settings.read(Files.writeString(dir.resolve("config.yml"), yaml), warnings::add);
    }

    @Test
    void legacyThresholdAndSafeDefaultsWorkWithOldConfiguration() throws IOException {
        assertEquals(new Settings(200, true, 40, 15, 60, 60),
                parse("learning_threshold: 200\ngenetic_algorithm: {population_size: 0}"));
        assertTrue(warnings.isEmpty());
    }

    @Test
    void boundsIntervalsAndDisablesAutoByDefaultWhenConfigured() throws IOException {
        assertEquals(new Settings(1, false, 10, 1, 600, 10), parse("""
                learning_threshold: -1
                auto: {enabled-by-default: false, delay-ticks: -1, cooldown-seconds: -5}
                undo-seconds: 1000
                save-interval-seconds: 0
                """));
        assertEquals(5, warnings.size());
    }

    @Test
    void rejectsQuotedFlagsAndNumbersAndClampsBeforeNarrowing() throws IOException {
        assertEquals(new Settings(1_000_000, false, 40, 15, 600, 60), parse("""
                learning_threshold: 4294967296
                auto: {enabled-by-default: 'false', delay-ticks: 45.5}
                undo-seconds: 9999999999999999999999999
                save-interval-seconds: '10'
                """));
        for (String path : List.of("learning_threshold", "auto.enabled-by-default", "auto.delay-ticks",
                "undo-seconds", "save-interval-seconds")) {
            assertTrue(warnings.stream().anyMatch(line -> line.contains(path)), path);
        }
    }

    @Test
    void invalidSectionsAndFlagsNeverSilentlyEnableAutomaticPlacement() throws IOException {
        assertFalse(parse("auto: false").automaticByDefault());
        assertFalse(parse("auto: {enabled-by-default: null}").automaticByDefault());
        assertFalse(parse("auto: {enabled-by-default: 'true'}").automaticByDefault());
        assertEquals(3, warnings.size());
    }

    @Test
    void malformedDocumentsAndDuplicateKeysFailStartup() {
        assertThrows(RuntimeException.class, () -> parse("auto: ["));
        assertThrows(RuntimeException.class, () -> parse("auto: {enabled-by-default: false, enabled-by-default: true}"));
        assertThrows(IllegalArgumentException.class, () -> parse("[auto, false]"));
    }
}
