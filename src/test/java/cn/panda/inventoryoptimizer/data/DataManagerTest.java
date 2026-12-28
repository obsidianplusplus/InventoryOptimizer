package cn.panda.inventoryoptimizer.data;

import cn.panda.inventoryoptimizer.algorithm.InventoryPlanner.Mode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class DataManagerTest {
    @TempDir Path directory;
    private final UUID id = UUID.randomUUID();
    private ExecutorService io;

    private DataManager create(int threshold) {
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        io = Executors.newSingleThreadExecutor();
        return new DataManager(directory, logger, threshold, io);
    }

    private DataManager open() {
        return open(40);
    }

    private DataManager open(int threshold) {
        DataManager manager = create(threshold);
        manager.join(id);
        drain();
        return manager;
    }

    private void drain() {
        // 同一文件线程上的标记任务，避免基于机器速度的 sleep。
        CompletableFuture.runAsync(() -> {}, io).orTimeout(5, TimeUnit.SECONDS).join();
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
                slotPreference:
                  STONE:
                    '9': 12
                    10: 21
                learningComplete: true
                """);
        try (DataManager manager = open()) {
            PlayerData data = manager.get(id);
            assertEquals(14, data.samples());
            assertEquals(12, data.preference("STONE", 9));
            assertEquals(21, data.preference("STONE", 10));
            assertEquals(0, data.preference("STONE", 40));
            assertEquals(0, data.usage("DIRT"));
            assertEquals(Mode.SMART, data.mode());
            assertNull(data.pinnedMaterial(9));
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
    void savesAndClearsBindingsWithoutLosingUnknownMaterialsOrSortMode() {
        try (DataManager manager = open()) {
            PlayerData data = manager.get(id);
            data.toggleLock(0);
            data.setMode(Mode.COMPACT);
            data.togglePin("FUTURE_ITEM", 0);
            data.togglePin("BOOK", 35);
        }
        try (DataManager manager = open()) {
            PlayerData data = manager.get(id);
            assertEquals(Mode.COMPACT, data.mode());
            assertEquals("FUTURE_ITEM", data.pinnedMaterial(0));
            assertEquals(35, data.pinnedSlot("BOOK"));
            data.clearLocks();
            data.clearPins();
        }
        try (DataManager manager = open()) {
            PlayerData data = manager.get(id);
            assertEquals(Mode.COMPACT, data.mode());
            assertTrue(data.lockedSlots().isEmpty());
            assertNull(data.pinnedMaterial(0));
            assertEquals(-1, data.pinnedSlot("BOOK"));
        }
    }

    @Test
    void quickRejoinsAndShutdownAlwaysSaveLatestChanges() {
        try (DataManager manager = open(31)) {
            // 故意阻塞写入，重连只能从最新待写快照恢复。
            var release = new CompletableFuture<Void>();
            io.execute(() -> release.completeOnTimeout(null, 5, TimeUnit.SECONDS).join());
            try {
                for (int i = 0; i < 30; i++) {
                    PlayerData data = manager.get(id);
                    assertEquals(i, data.samples());
                    data.recordUse("STONE", 17);
                    manager.flush();
                    manager.unload(id);
                    manager.join(id);
                }
                PlayerData data = manager.get(id);
                data.recordPlacement("DIAMOND", 13);
                assertTrue(data.ready(31));
            } finally {
                release.complete(null);
            }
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
    @ValueSource(strings = {"lockedSlots: [0, 1", "lockedSlots: [2, invalid]", "automatic: wrong",
            "mode: UNKNOWN", "pins: [BOW]", "pins: {BOW: 36}", "pins: {BOOK: 1, BOW: 1}", "pins: {AIR: 2}",
            "samples: '80'", "samples: 1.2", "samples: -1", "samples: 9223372036854775808", "samples: null",
            "learningComplete: 'true'", "automatic: null", "itemUsage: {STONE: '45'}", "itemUsage: {STONE: -1}",
            "itemUsage: {STONE: 4294967297}", "itemUsage: {BAD.PATH: 3}", "slotPreference: {STONE: 3}",
            "slotPreference: {STONE: {'9': '18'}}", "slotPreference: {STONE: {'9': 1.1}}",
            "slotPreference: {STONE: {36: 3}}", "slotPreference: {STONE: {bad: 3}}",
            "slotPreference: {STONE: {9: 2147483648}}", "slotPreference: {STONE: {9: 2, '9': 3}}",
            "lockedSlots: [1, 2, 3]\nlockedSlots: [4]", "itemUsage: {STONE: 1, STONE: 2}",
            "lockedSlots: [0, 0]", "lockedSlots: [4294967297]", "pins: {BOW: 4294967297}",
            "unknownFlag: true", "[]", "null"})
    void damagedYamlIsPreservedAndProfileStaysDisabledUntilReconnect(String damaged) throws IOException {
        Files.writeString(file(), damaged);
        try (DataManager manager = open()) {
            PlayerData data = manager.get(id);
            assertFalse(data.available());
            assertFalse(data.automatic(true));
            assertFalse(data.ready(0));
            data.recordUse("BOW", 1);
            data.toggleLock(4);
            data.togglePin("BOOK", 12);
            data.setMode(Mode.CATEGORY);
            data.resetLearning();
            manager.flush();
            manager.unload(id);
        }
        assertEquals(damaged, Files.readString(file()));
    }

    @Test
    void validationReportsExactMalformedField() {
        var input = new StringReader("slotPreference: {STONE: {'9': '18'}}");
        var failure = assertThrows(IllegalArgumentException.class, () -> ProfileCodec.decode(id, input));
        assertTrue(failure.getMessage().contains("slotPreference.STONE.9"));
    }

    @Test
    void completionSurvivesRaisedThresholdWithoutAnyStatusQuery() throws IOException {
        try (DataManager manager = open(2)) {
            manager.get(id).recordUse("STONE", 1);
            manager.get(id).recordPlacement("BOW", 10);
        }
        try (DataManager manager = open(100)) {
            assertTrue(manager.get(id).ready(100));
            manager.get(id).resetLearning();
        }
        try (DataManager manager = open(100)) {
            assertFalse(manager.get(id).ready(100));
        }
        Files.writeString(file(), "itemUsage: {STONE: 2}");
        try (DataManager manager = open(2)) {
            manager.unload(id); // 仅载入旧档，不发起任何查询。
        }
        try (DataManager manager = open(100)) {
            assertTrue(manager.get(id).ready(100));
        }
    }

    @Test
    void lateReadCannotMutateOrReinstallAnExpiredSession() throws IOException {
        Files.writeString(file(), "lockedSlots: [1]");
        try (DataManager manager = create(40)) {
            var release = new CompletableFuture<Void>();
            io.execute(() -> release.completeOnTimeout(null, 5, TimeUnit.SECONDS).join());
            try {
                manager.join(id);
                assertTrue(manager.loading(id));
                PlayerData loading = manager.get(id);
                assertFalse(loading.available());
                loading.toggleLock(12);
                loading.recordUse("BOW", 1);
                manager.unload(id);
                assertFalse(manager.loading(id));
                assertFalse(manager.get(id).available());
                Files.writeString(file(), "lockedSlots: [2]\npins: {BOW: 13}");
                manager.join(id);
                assertFalse(manager.get(id).available());
            } finally {
                release.complete(null);
            }
            drain();
            PlayerData current = manager.get(id);
            assertFalse(manager.loading(id));
            assertTrue(current.available());
            assertEquals(Set.of(2), current.lockedSlots());
            assertEquals(13, current.pinnedSlot("BOW"));
            assertEquals(0, current.samples());
            current.toggleLock(4);
            manager.join(id);
            assertSame(current, manager.get(id));
            assertEquals(Set.of(2, 4), current.lockedSlots());
        }
    }

    @Test
    void failedProfileIsRetriedOnlyAfterReconnect() throws IOException {
        Files.writeString(file(), "samples: '3'");
        try (DataManager manager = open()) {
            assertFalse(manager.get(id).available());
            assertFalse(manager.loading(id));
            Files.writeString(file(), "samples: 3");
            assertFalse(manager.get(id).available());
            manager.unload(id);
            manager.join(id);
            drain();
            assertEquals(3, manager.get(id).samples());
        }
    }

    @Test
    void shutdownDiscardsUnclaimedReadsAndStopsNewSessions() {
        DataManager manager = create(40);
        manager.join(id);
        manager.close();
        assertTrue(io.isTerminated());
        manager.join(id);
        assertFalse(manager.loading(id));
        assertFalse(manager.get(id).available());
        assertFalse(Files.exists(file()));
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
