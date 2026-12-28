package cn.panda.inventoryoptimizer.algorithm;

import cn.panda.inventoryoptimizer.algorithm.InventoryPlanner.Mode;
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
    void maximumWeightMatchesExhaustiveSearchOnSmallRectangularMatrices() {
        Random random = new Random(211);
        for (int trial = 0; trial < 200; trial++) {
            int rows = 1 + random.nextInt(5);
            int cols = rows + random.nextInt(3);
            long[][] weights = new long[rows][cols];
            for (long[] row : weights) Arrays.setAll(row, i -> random.nextInt(8));
            int[] assignment = PreferenceMatcher.maximize(weights, rows);
            assertEquals(rows, Arrays.stream(assignment).distinct().count());
            long actual = 0;
            for (int row = 0; row < rows; row++) actual += weights[row][assignment[row]];
            assertEquals(bestScore(weights, 0, 0), actual);
        }
    }

    private static long bestScore(long[][] weights, int row, int occupied) {
        if (row == weights.length) return 0;
        long best = 0;
        for (int slot = 0; slot < weights[row].length; slot++) {
            if ((occupied & (1 << slot)) != 0) continue;
            long score = weights[row][slot] + bestScore(weights, row + 1, occupied | (1 << slot));
            best = Math.max(best, score);
        }
        return best;
    }

    @Test
    void globalAssignmentBeatsGreedySelectionWithoutSpeculativeAutoMoves() {
        slots[12] = PICK;
        slots[13] = BREAD;
        habits.prefer(PICK, 19, 12);
        habits.prefer(PICK, 20, 8);
        habits.prefer(BREAD, 19, 6);
        // 12²/20 = 7.2 to the pick alone, versus 6 + 8²/20 = 9.2 to the pair.
        int[] smart = plan(slots, habits, Set.of(), false);
        assertEquals(13, smart[19]);
        assertEquals(12, smart[20]);
        int[] auto = plan(slots, habits, Set.of(), true);
        assertEquals(13, auto[19]);
        assertEquals(12, auto[12]);
        assertEquals(20, auto[20]);
        assertEquals(12, plan(slots, habits, Set.of(20), false)[19]);
        assertNotEquals(12, plan(slots, habits, Set.of(19), false)[20]);
    }

    @Test
    void pinnedMaterialBeatsLearnedHabitsAndRespectsBothKindsOfLocks() {
        slots[12] = PICK;
        slots[13] = BREAD;
        habits.pins.put(19, BREAD.material());
        habits.prefer(PICK, 19, Integer.MAX_VALUE);
        habits.prefer(BREAD, 21, 30);
        assertTrue(InventoryPlanner.canAutoPlace(BREAD.material(), habits, Set.of()));
        for (boolean auto : new boolean[]{false, true}) {
            assertEquals(13, plan(slots, habits, Set.of(), auto)[19]);
            assertEquals(19, plan(slots, habits, Set.of(19), auto)[19]);
            assertEquals(12, plan(slots, habits, Set.of(13), auto)[19]);
        }
        slots[13] = null;
        assertEquals(12, plan(slots, habits, Set.of(), false)[19]);
    }

    @Test
    void pinnedPickupWorksBeforeLearningButNeverEjectsUnrelatedItems() {
        slots[12] = PICK;
        habits.pins.put(20, PICK.material());
        assertTrue(InventoryPlanner.canAutoPlace(PICK.material(), habits, Set.of()));
        assertFalse(InventoryPlanner.canAutoPlace(PICK.material(), habits, Set.of(20)));
        assertEquals(12, plan(slots, habits, Set.of(), true)[20]);
        slots[20] = BREAD;
        assertArrayEquals(IDENTITY, plan(slots, habits, Set.of(), true));
        habits.pins.clear();
        habits.pins.put(3, PICK.material());
        assertFalse(InventoryPlanner.canAutoPlace(PICK.material(), habits, Set.of()));
    }

    @Test
    void blockedPinRetriesFeasibleSwapWithoutMovingStrongerCompetitor() {
        Stack emerald = new Stack("EMERALD", 3, false);
        Stack carrot = new Stack("CARROT", 9, false);
        slots[9] = BREAD;
        slots[10] = emerald;
        slots[11] = carrot;
        habits.pins.put(9, emerald.material());
        habits.prefer(BREAD, 10, 6);
        habits.prefer(carrot, 10, 9);

        int[] swap = IDENTITY.clone();
        swap[9] = 10;
        swap[10] = 9;
        assertArrayEquals(swap, plan(slots, habits, Set.of(), true));
        assertArrayEquals(IDENTITY, plan(slots, habits, Set.of(9), true));
        assertArrayEquals(IDENTITY, plan(slots, habits, Set.of(10), true));
        habits.prefer(BREAD, 10, 5);
        assertArrayEquals(IDENTITY, plan(slots, habits, Set.of(), true));
    }

    @Test
    void retryFollowsOnlyValidChainsAndKeepsExistingPins() {
        slots[12] = PICK;
        slots[13] = BREAD;
        slots[14] = WOOL;
        slots[15] = new Stack("STONE", 2, true);
        habits.pins.put(13, PICK.material());
        habits.prefer(BREAD, 14, 6);
        habits.prefer(slots[15], 14, 10);
        habits.prefer(WOOL, 16, 7);

        int[] chain = IDENTITY.clone();
        chain[12] = 16;
        chain[13] = 12;
        chain[14] = 13;
        chain[16] = 14;
        assertArrayEquals(chain, plan(slots, habits, Set.of(), true));
        assertArrayEquals(IDENTITY, plan(slots, habits, Set.of(16), true));
        slots[16] = new Stack("DIRT", 3, true);
        assertArrayEquals(IDENTITY, plan(slots, habits, Set.of(), true));

        // 石头也有有效绑定时，不得让面包使用它的目标格。
        slots[16] = null;
        habits.pins.put(14, slots[15].material());
        int[] preserve = IDENTITY.clone();
        preserve[15] = 16;
        preserve[14] = 15;
        preserve[16] = 14;
        assertArrayEquals(preserve, plan(slots, habits, Set.of(), true));
    }

    @Test
    void retryChoosesTheOnlyFeasibleSourceAmongRepeatedStacks() {
        slots[9] = BREAD;
        slots[10] = PICK;
        slots[11] = new Stack("IRON_PICKAXE", 2, false);
        slots[12] = WOOL;
        habits.pins.put(9, PICK.material());
        habits.prefer(BREAD, 10, 6);
        habits.prefer(WOOL, 10, Integer.MAX_VALUE);
        int[] swap = IDENTITY.clone();
        swap[9] = 10;
        swap[10] = 9;
        assertArrayEquals(swap, plan(slots, habits, Set.of(), true));
        assertArrayEquals(IDENTITY, plan(slots, habits, Set.of(10), true));
    }

    @Test
    void retryCanCompleteAPreviouslyBlockedChainInOnePass() {
        slots[9] = BREAD;
        slots[10] = PICK;
        slots[12] = WOOL;
        slots[13] = new Stack("CARROT", 2, false);
        habits.pins.put(9, PICK.material());
        habits.prefer(BREAD, 11, 6);
        habits.prefer(WOOL, 11, 9);
        habits.prefer(slots[13], 10, 7);
        int[] expected = IDENTITY.clone();
        expected[9] = 10;
        expected[10] = 13;
        expected[11] = 9;
        expected[13] = 11;
        assertArrayEquals(expected, plan(slots, habits, Set.of(), true));
        Stack[] after = Arrays.stream(expected).mapToObj(i -> slots[i]).toArray(Stack[]::new);
        assertArrayEquals(IDENTITY, plan(after, habits, Set.of(), true));
    }

    @Test
    void categoryUsesEdibleFlagWithoutConfusingFishBucketsOrPotions() {
        slots[9] = new Stack("STONE", 1, true, false);
        slots[10] = new Stack("TROPICAL_FISH", 2, false, true);
        slots[11] = new Stack("SPLASH_POTION", 1, false, false);
        slots[12] = new Stack("ROTTEN_FLESH", 4, false, true);
        slots[13] = new Stack("TROPICAL_FISH_BUCKET", 1, false, false);
        slots[14] = new Stack("CAKE", 1, true, false);
        slots[15] = new Stack("HONEY_BOTTLE", 1, false, false);
        slots[16] = new Stack("FUTURE_FOOD", 1, false, true);
        int[] order = plan(slots, habits, Set.of(), false, Mode.CATEGORY);
        assertArrayEquals(new int[]{13, 15, 14, 10, 12, 16, 11, 9}, Arrays.copyOfRange(order, 9, 17));
    }

    @Test
    void alternateModesKeepHotbarAndLockedSlotsAndIgnorePins() {
        slots[1] = BREAD;
        slots[11] = WOOL;
        slots[14] = new Stack("ARROW", 5, false);
        slots[17] = PICK;
        slots[20] = BREAD;
        habits.pins.put(5, PICK.material());
        habits.prefer(BREAD, 27, 15);
        habits.usage.put(WOOL.material(), 100);
        int[] compact = plan(slots, habits, Set.of(10), false, Mode.COMPACT);
        int[] category = plan(slots, habits, Set.of(10), false, Mode.CATEGORY);
        for (int[] plan : new int[][]{compact, category}) {
            assertArrayEquals(Arrays.copyOf(IDENTITY, 9), Arrays.copyOf(plan, 9));
            assertEquals(10, plan[10]);
            assertArrayEquals(IDENTITY, Arrays.stream(plan).sorted().toArray());
        }
        assertArrayEquals(new int[]{11, 10, 14, 17, 20}, Arrays.copyOfRange(compact, 9, 14));
        assertArrayEquals(new int[]{17, 10, 14, 20, 11}, Arrays.copyOfRange(category, 9, 14));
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
        private final Map<Integer, String> pins = new HashMap<>();
        private final Map<String, int[]> placements = new HashMap<>();

        void prefer(Stack stack, int slot, int points) {
            placements.computeIfAbsent(stack.material(), k -> new int[36])[slot] = points;
        }

        @Override public int usage(String material) {
            return usage.getOrDefault(material, 0);
        }

        @Override public String pinnedMaterial(int slot) {
            return pins.get(slot);
        }

        @Override public int preference(String material, int slot) {
            int[] scores = placements.get(material);
            return scores == null ? 0 : scores[slot];
        }
    }
}
