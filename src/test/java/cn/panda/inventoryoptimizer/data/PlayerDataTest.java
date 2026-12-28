package cn.panda.inventoryoptimizer.data;

import cn.panda.inventoryoptimizer.algorithm.InventoryPlanner.Mode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PlayerDataTest {
    private final PlayerData data = new PlayerData(UUID.randomUUID());

    @Test
    void pinningMovesReplacesAndTogglesWithoutChangingLocks() {
        data.toggleLock(35);
        assertTrue(data.togglePin("BOW", 0));
        assertTrue(data.togglePin("STONE", 35));
        assertEquals("BOW", data.pinnedMaterial(0));
        assertTrue(data.togglePin("BOW", 35));
        assertNull(data.pinnedMaterial(0));
        assertEquals("BOW", data.pinnedMaterial(35));
        assertEquals(-1, data.pinnedSlot("STONE"));
        assertEquals(35, data.pinnedSlot("BOW"));
        assertFalse(data.togglePin("BOW", 35));
        assertEquals(-1, data.pinnedSlot("BOW"));
        assertNull(data.pinnedMaterial(35));
        assertEquals(Set.of(35), data.lockedSlots());
    }

    @Test
    void learningResetPreservesPlayerChoicesAndTopMaterialsBreakTiesByName() {
        data.toggleLock(8);
        data.setMode(Mode.CATEGORY);
        data.setAutomatic(false);
        data.togglePin("STONE", 30);
        data.recordUse("STONE", 1);
        data.recordUse("BOW", 2);
        data.recordUse("WOOL", 4);
        data.recordUse("WOOL", 4);
        data.recordPlacement("BOOK", 19);
        assertTrue(data.ready(5));
        assertEquals(List.of("WOOL", "BOW", "STONE"), data.topMaterials(20));
        assertEquals(List.of("WOOL", "BOW"), data.topMaterials(2));
        assertTrue(data.topMaterials(-1).isEmpty());
        data.takeChanges();
        data.resetLearning();
        PlayerData restored = new PlayerData(data.takeChanges());
        assertTrue(restored.topMaterials(10).isEmpty());
        assertEquals(0, restored.preference("BOOK", 19));
        assertEquals(0, restored.samples());
        assertFalse(restored.ready(1));
        assertEquals(Mode.CATEGORY, restored.mode());
        assertFalse(restored.automatic(true));
        assertEquals(30, restored.pinnedSlot("STONE"));
        assertEquals(Set.of(8), restored.lockedSlots());
    }

    @Test
    void placementCarriesMoreSlotEvidenceButDoesNotInflateUseCount() {
        data.recordUse("BOW", 0);
        data.recordPlacement("BOW", 17);
        assertEquals(2, data.samples());
        assertEquals(1, data.usage("BOW"));
        assertEquals(1, data.preference("BOW", 0));
        assertEquals(3, data.preference("BOW", 17));
        assertFalse(data.ready(3));
        assertTrue(data.ready(2));
        assertFalse(data.ready(200));
        assertFalse(data.takeChanges().complete());
        assertTrue(data.ready(2));
        assertNull(data.takeChanges());
    }

    @Test
    void recencyAdaptsWithoutDroppingLearningProgressOrUnrelatedPositions() {
        for (int i = 0; i < 255; i++) data.recordUse("PICKAXE", 1);
        int previous = data.preference("PICKAXE", 1);
        data.recordUse("STONE", 7);
        assertEquals(127, data.usage("PICKAXE"));
        assertEquals(previous, data.preference("PICKAXE", 1));
        for (int i = 0; i < 12; i++) data.recordPlacement("PICKAXE", 8);
        assertTrue(data.preference("PICKAXE", 8) > data.preference("PICKAXE", 1));
        assertEquals(268, data.samples());
        assertTrue(data.ready(260));
    }

    @Test
    void invalidObservationsAndLocksCannotDirtyNewProfiles() {
        data.recordUse("STONE", 36);
        data.recordUse("AIR", 1);
        data.recordPlacement("BOW", -1);
        assertFalse(data.toggleLock(40));
        assertFalse(data.togglePin("STONE", 36));
        assertFalse(data.togglePin("AIR", 0));
        assertFalse(data.togglePin("invalid.material", 1));
        data.setMode(Mode.SMART);
        data.clearPins();
        data.clearLocks();
        data.resetLearning();
        assertTrue(data.lockedSlots().isEmpty());
        assertEquals(0, data.samples());
        assertNull(data.takeChanges());
    }

    @Test
    void queuedSnapshotIsDetachedFromBothLiveAndReconnectedProfiles() {
        assertTrue(data.automatic(true));
        assertFalse(data.automatic(false));
        data.recordUse("BOW", 0);
        data.setAutomatic(false);
        assertTrue(data.toggleLock(23));
        data.togglePin("BOW", 3);
        data.setMode(Mode.COMPACT);
        PlayerData.Snapshot pending = data.takeChanges();
        assertNull(data.takeChanges());
        assertFalse(data.toggleLock(23));
        data.clearPins();
        data.setMode(Mode.CATEGORY);
        data.recordPlacement("BOW", 0);
        PlayerData rejoined = new PlayerData(pending);
        assertEquals(Set.of(23), rejoined.lockedSlots());
        assertEquals(1, rejoined.preference("BOW", 0));
        assertFalse(rejoined.automatic(true));
        assertEquals(Mode.COMPACT, rejoined.mode());
        assertEquals(3, rejoined.pinnedSlot("BOW"));
        rejoined.togglePin("BOW", 18);
        assertEquals("BOW", pending.pins().get(3));
        rejoined.recordUse("BOW", 0);
        assertEquals(1, pending.preferences().get("BOW")[0]);
    }
}
