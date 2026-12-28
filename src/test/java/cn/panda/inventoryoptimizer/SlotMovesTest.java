package cn.panda.inventoryoptimizer;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class SlotMovesTest {
    private static int[] identity() {
        return IntStream.range(0, 36).toArray();
    }

    @Test
    void rejectsInvalidSourcesDuplicatesAndLockedDestinationsBeforeWriting() {
        int[] plan = identity();
        plan[17] = -1;
        assertThrows(IllegalArgumentException.class, () -> SlotMoves.inverse(plan, Set.of()));
        plan[17] = 36;
        assertThrows(IllegalArgumentException.class, () -> SlotMoves.inverse(plan, Set.of()));
        plan[17] = 18;
        assertThrows(IllegalArgumentException.class, () -> SlotMoves.inverse(plan, Set.of()));
        plan[18] = 17;
        assertThrows(IllegalArgumentException.class, () -> SlotMoves.inverse(plan, Set.of(17)));
        assertThrows(IllegalArgumentException.class, () -> SlotMoves.inverse(new int[41], Set.of()));
    }

    @Test
    void movesOnlyChangedSlotsAndReversesFromLiveContents() {
        String[] items = new String[36];
        items[9] = "named sword";
        items[10] = "other sword";
        String[] original = items.clone();
        int[] plan = identity();
        plan[9] = 11;
        plan[10] = 9;
        plan[11] = 10;
        int[] inverse = SlotMoves.inverse(plan, Set.of(0, 8, 12));
        SlotMoves.write(items.clone(), plan, (slot, item) -> {
            assertTrue(slot >= 9 && slot <= 11);
            items[slot] = item;
        });
        assertNull(items[9]);
        assertEquals(original[9], items[10]);
        assertEquals(original[10], items[11]);
        SlotMoves.write(items.clone(), inverse, (slot, item) -> items[slot] = item);
        assertArrayEquals(original, items);
    }

    @Test
    void swappingEmptySlotsNeedsNoNetworkWrites() {
        int[] plan = identity();
        plan[16] = 17;
        plan[17] = 16;
        SlotMoves.write(new String[36], plan, (slot, item) -> fail("Unnecessary write to " + slot));
    }

    @Test
    void unchangedEmptySlotDoesNotBlockUndoOrGetWritten() {
        String[] current = new String[36];
        current[9] = "dirt";
        int[] undo = identity();
        undo[9] = 10;
        undo[10] = 11;
        undo[11] = 9;
        assertTrue(SlotMoves.changes(current, undo, 9));
        assertFalse(SlotMoves.changes(current, undo, 10));
        assertTrue(SlotMoves.changes(current, undo, 11));
        SlotMoves.write(current.clone(), undo, (i, item) -> {
            assertNotEquals(10, i);
            current[i] = item;
        });
        assertNull(current[9]);
        assertEquals("dirt", current[11]);
    }

    @Test
    void serverSetterFailureRestoresEvenThePartiallyWrittenSlot() {
        String[] items = new String[36];
        items[10] = "first";
        items[11] = "second";
        String[] snapshot = items.clone();
        int[] plan = identity();
        plan[10] = 11;
        plan[11] = 10;
        assertThrows(IllegalStateException.class, () -> SlotMoves.write(snapshot, plan, (slot, item) -> {
            items[slot] = item;
            if (slot == 11 && "first".equals(item)) throw new IllegalStateException("write interrupted");
        }));
        assertArrayEquals(snapshot, items);
    }
}
