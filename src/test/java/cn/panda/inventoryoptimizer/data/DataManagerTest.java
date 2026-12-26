package cn.panda.inventoryoptimizer.data;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class DataManagerTest {
    @TempDir Path directory;
    private final UUID id = UUID.randomUUID();

    private DataManager open() {
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        return new DataManager(directory, logger);
    }

    private Path file() {
        return directory.resolve(id + ".yml");
    }

    @Test
    void preservesLegacyCountsFlagsAndMaterialsUnknownToCurrentServer() throws IOException {
        Files.writeString(file(), """
                itemUsage:
                  STONE: 10
                  NEW_ITEM: 4
                  DIRT: -3
                slotPreference:
                  STONE:
                    '9': 12
                    '40': 21
                    bad: 100
                learningComplete: true
                """);
        try (DataManager manager = open()) {
            PlayerData data = manager.get(id);
            assertEquals(14, data.samples());
            assertEquals(12, data.preference("STONE", 9));
            assertEquals(0, data.preference("STONE", 40));
            assertEquals(0, data.usage("DIRT"));
            assertTrue(data.ready(200));
            data.toggleLock(9);
            data.setAutomatic(false);
        }
        try (DataManager manager = open()) {
            PlayerData restored = manager.get(id);
            assertEquals(14, restored.samples());
            assertEquals(4, restored.usage("NEW_ITEM"));
            assertEquals(12, restored.preference("STONE", 9));
            assertTrue(restored.ready(200));
            assertEquals(Set.of(9), restored.lockedSlots());
            assertFalse(restored.automatic(true));
        }
    }

    @Test
    void quickRejoinsAndShutdownAlwaysSaveLatestChanges() {
        try (DataManager manager = open()) {
            for (int i = 0; i < 30; i++) {
                PlayerData data = manager.get(id);
                assertEquals(i, data.samples());
                data.recordUse("STONE", 17);
                manager.flush();
                manager.unload(id);
            }
            PlayerData data = manager.get(id);
            data.recordPlacement("DIAMOND", 13);
            assertTrue(data.ready(31));
        }
        try (DataManager manager = open()) {
            PlayerData restored = manager.get(id);
            assertEquals(31, restored.samples());
            assertEquals(30, restored.preference("STONE", 17));
            assertEquals(3, restored.preference("DIAMOND", 13));
            assertTrue(restored.automatic(true));
            assertFalse(restored.automatic(false));
            assertTrue(restored.ready(200));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"lockedSlots: [0, 1", "lockedSlots: [2, invalid]", "automatic: wrong"})
    void damagedYamlIsPreservedAndProfileStaysDisabledUntilReconnect(String damaged) throws IOException {
        Files.writeString(file(), damaged);
        try (DataManager manager = open()) {
            PlayerData data = manager.get(id);
            assertFalse(data.available());
            assertFalse(data.automatic(true));
            assertFalse(data.ready(0));
            data.recordUse("BOW", 1);
            data.toggleLock(4);
            manager.unload(id);
        }
        assertEquals(damaged, Files.readString(file()));
    }

    @Test
    void loadingAndUnloadingCleanProfileCreatesNoFile() {
        try (DataManager manager = open()) {
            assertTrue(manager.get(id).available());
            manager.flush();
            manager.unload(id);
        }
        assertFalse(Files.exists(file()));
    }
}
