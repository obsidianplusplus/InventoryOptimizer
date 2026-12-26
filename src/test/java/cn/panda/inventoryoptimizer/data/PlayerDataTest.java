package cn.panda.inventoryoptimizer.data;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PlayerDataTest {
    private final PlayerData data = new PlayerData(UUID.randomUUID());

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
        assertTrue(data.ready(200));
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
        PlayerData.Snapshot pending = data.takeChanges();
        assertNull(data.takeChanges());
        assertFalse(data.toggleLock(23));
        data.recordPlacement("BOW", 0);
        PlayerData rejoined = new PlayerData(pending);
        assertEquals(Set.of(23), rejoined.lockedSlots());
        assertEquals(1, rejoined.preference("BOW", 0));
        assertFalse(rejoined.automatic(true));
        rejoined.recordUse("BOW", 0);
        assertEquals(1, pending.preferences().get("BOW")[0]);
    }
}
