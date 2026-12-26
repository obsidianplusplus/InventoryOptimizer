package cn.panda.inventoryoptimizer.algorithm;

import cn.panda.inventoryoptimizer.algorithm.InventoryPlanner.Stack;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.IntStream;

import static cn.panda.inventoryoptimizer.algorithm.InventoryPlanner.plan;
import static org.junit.jupiter.api.Assertions.*;

class InventoryPlannerTest {
    private static final int[] IDENTITY = IntStream.range(0, 36).toArray();
    private static final Stack PICK = new Stack("IRON_PICKAXE", 1, false);
    private static final Stack WOOL = new Stack("RED_WOOL", 32, true);
    private static final Stack BREAD = new Stack("BREAD", 8, false);

    private final Stack[] slots = new Stack[36];
    private final Habits habits = new Habits();

    @Test
    void coldStartGroupsFamiliesAndOrdersAmountsWithoutTouchingHotbar() {
        slots[3] = BREAD;
        slots[10] = WOOL;
        slots[15] = new Stack("STONE", 1, true);
        slots[18] = new Stack("BLUE_WOOL", 1, true);
        slots[20] = new Stack("RED_WOOL", 64, true);
        slots[25] = PICK;
        slots[26] = PICK;
        slots[27] = BREAD;

        assertArrayEquals(IDENTITY, plan(slots, habits, Set.of(), true));
        int[] manual = plan(slots, habits, Set.of(), false);
        assertArrayEquals(Arrays.copyOf(IDENTITY, 9), Arrays.copyOf(manual, 9));
        assertArrayEquals(new int[]{27, 25, 26, 15, 18, 20, 10}, Arrays.copyOfRange(manual, 9, 16));
        assertNull(slots[manual[16]]);
    }

    @Test
    void usagePromotesItemsButManualKeepsConfidentPlacements() {
        slots[9] = PICK;
        slots[11] = WOOL;
        slots[14] = BREAD;
        habits.usage.put(WOOL.material(), 30);
        habits.prefer(PICK, 22, 3);
        habits.prefer(PICK, 9, 2);
        int[] manual = plan(slots, habits, Set.of(), false);
        assertEquals(9, manual[22]);
        assertEquals(11, manual[9]);
        assertEquals(14, manual[10]);
        assertArrayEquals(IDENTITY, plan(slots, habits, Set.of(), true));
    }

    @Test
    void autoPickupFilterSkipsWeakHotbarAndLockedPreferences() {
        String key = BREAD.material();
        assertFalse(InventoryPlanner.canAutoPlace(key, habits, Set.of()));
        habits.prefer(BREAD, 18, 5);
        assertFalse(InventoryPlanner.canAutoPlace(key, habits, Set.of()));
        habits.prefer(BREAD, 18, 6);
        assertTrue(InventoryPlanner.canAutoPlace(key, habits, Set.of()));
        assertFalse(InventoryPlanner.canAutoPlace(key, habits, Set.of(18)));
        habits.prefer(BREAD, 8, 30);
        assertFalse(InventoryPlanner.canAutoPlace(key, habits, Set.of()));
    }

    @Test
    void automaticNeedsBothEvidenceAndConcentration() {
        slots[9] = BREAD;
        habits.prefer(BREAD, 17, 5);
        assertArrayEquals(IDENTITY, plan(slots, habits, Set.of(), true));
        habits.prefer(BREAD, 17, 6);
        habits.prefer(BREAD, 19, 4);
        assertArrayEquals(IDENTITY, plan(slots, habits, Set.of(), true));
        habits.prefer(BREAD, 19, 3);
        int[] expected = IDENTITY.clone();
        expected[9] = 17;
        expected[17] = 9;
        assertArrayEquals(expected, plan(slots, habits, Set.of(), true));
    }

    @Test
    void automaticFollowsChainsOnlyToEmptySlotsOrClosedCycles() {
        slots[10] = BREAD;
        slots[19] = PICK;
        habits.prefer(BREAD, 19, 6);
        habits.prefer(PICK, 28, 7);
        int[] rotated = IDENTITY.clone();
        rotated[10] = 28;
        rotated[19] = 10;
        rotated[28] = 19;
        assertArrayEquals(rotated, plan(slots, habits, Set.of(), true));
        slots[28] = WOOL;
        assertArrayEquals(IDENTITY, plan(slots, habits, Set.of(), true));
        habits.prefer(WOOL, 10, 8);
        assertArrayEquals(rotated, plan(slots, habits, Set.of(), true));
        assertArrayEquals(IDENTITY, plan(slots, habits, Set.of(19), true));
    }

    @Test
    void repeatedMaterialDoesNotStealAnotherSlotOrReplaceCorrectStack() {
        slots[4] = PICK;
        slots[12] = PICK;
        slots[16] = PICK;
        slots[21] = BREAD;
        habits.prefer(PICK, 21, 6);
        habits.prefer(BREAD, 16, 6);
        int[] expected = IDENTITY.clone();
        expected[16] = 21;
        expected[21] = 16;
        assertArrayEquals(expected, plan(slots, habits, Set.of(), true));
        slots[21] = PICK;
        assertArrayEquals(IDENTITY, plan(slots, habits, Set.of(), true));
    }

    @Test
    void learnedHotbarPlacementRespectsLocksEvenWithLargeCounts() {
        slots[12] = PICK;
        habits.prefer(PICK, 0, Integer.MAX_VALUE);
        habits.prefer(PICK, 1, 1_000_000_000);
        for (boolean auto : new boolean[]{true, false}) {
            assertEquals(12, plan(slots, habits, Set.of(), auto)[0]);
            int[] locked = plan(slots, habits, Set.of(0), auto);
            assertEquals(0, locked[0]);
            assertEquals(1, locked[1]);
            assertEquals(12, plan(slots, habits, Set.of(12), auto)[12]);
        }
    }

    @Test
    void conflictingPreferencesFavorConcentrationAndKeepTiedIncumbent() {
        slots[10] = PICK;
        slots[18] = BREAD;
        habits.prefer(PICK, 18, 10);
        habits.prefer(PICK, 19, 8);
        habits.prefer(BREAD, 18, 6);
        assertEquals(18, plan(slots, habits, Set.of(), false)[18]);
        habits.prefer(PICK, 18, 6);
        habits.prefer(PICK, 19, 0);
        assertEquals(18, plan(slots, habits, Set.of(), false)[18]);
        habits.prefer(PICK, 18, 7);
        assertEquals(10, plan(slots, habits, Set.of(), false)[18]);
    }

    @Test
    void rejectsWholePlayerInventoryIncludingEquipment() {
        assertThrows(IllegalArgumentException.class, () -> plan(new Stack[41], habits, Set.of(), false));
    }

    @Test
    void randomPlansArePermutationsDeterministicAndIdempotent() {
        Random random = new Random(2631);
        for (int trial = 0; trial < 500; trial++) {
            Set<Integer> locks = new HashSet<>();
            Habits profile = new Habits();
            for (int i = 0; i < slots.length; i++) {
                if (random.nextInt(6) == 0) locks.add(i);
                if (random.nextInt(4) == 0 && trial % 2 == 0) {
                    slots[i] = null;
                    continue;
                }
                int kind = random.nextInt(24);
                Stack stack = new Stack("ITEM_" + kind, random.nextInt(64) + 1, kind % 2 == 0);
                slots[i] = stack;
                profile.usage.put(stack.material(), random.nextInt(200));
                profile.prefer(stack, random.nextInt(36), random.nextInt(30));
            }
            for (boolean auto : new boolean[]{true, false}) {
                Stack[] before = slots.clone();
                int[] result = plan(slots, profile, locks, auto);
                assertArrayEquals(before, slots);
                assertArrayEquals(IDENTITY, Arrays.stream(result).sorted().toArray());
                assertArrayEquals(result, plan(slots, profile, locks, auto));
                Stack[] after = new Stack[36];
                for (int i = 0; i < after.length; i++) {
                    if (locks.contains(i)) assertEquals(i, result[i]);
                    after[i] = slots[result[i]];
                    if (auto && result[i] != i && after[i] != null) {
                        assertTrue(profile.preference(after[i].material(), i) >= 6);
                    }
                }
                assertArrayEquals(IDENTITY, plan(after, profile, locks, auto), "trial " + trial + " auto=" + auto);
            }
        }
    }

    private static final class Habits implements InventoryPlanner.Preferences {
        private final Map<String, Integer> usage = new HashMap<>();
        private final Map<String, int[]> placements = new HashMap<>();

        void prefer(Stack stack, int slot, int points) {
            placements.computeIfAbsent(stack.material(), k -> new int[36])[slot] = points;
        }

        @Override public int usage(String material) {
            return usage.getOrDefault(material, 0);
        }

        @Override public int preference(String material, int slot) {
            int[] scores = placements.get(material);
            return scores == null ? 0 : scores[slot];
        }
    }
}
