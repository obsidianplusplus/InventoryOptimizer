package cn.panda.inventoryoptimizer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PickupBatchTest {
    private record Item(String components, int quantity) {}
    private final Item loot = new Item("emerald:loot", 3);
    private final Item award = new Item("emerald:award", 32);
    private final Item[] slots = new Item[36];
    private final PickupBatch<Item> batch = new PickupBatch<>(10, Item::quantity,
            (left, right) -> left.components().equals(right.components()));

    @Test
    void onlyConfirmedSourceCanMoveEvenWhenAnotherStackHasTheSameMaterial() {
        slots[10] = loot;
        batch.observe(slots, loot);
        slots[19] = loot;
        slots[20] = award;
        batch.confirm(slots);
        assertTrue(batch.hasCandidates());
        assertTrue(batch.protectedSlot(10, loot));
        assertTrue(batch.protectedSlot(10, null));
        assertFalse(batch.protectedSlot(19, loot));
        assertTrue(batch.protectedSlot(20, award));
        assertTrue(batch.protectedSlot(21, loot));
        assertFalse(batch.protectedSlot(24, null));
    }

    @Test
    void componentAndQuantityChangesAfterConfirmationInvalidateThatSource() {
        batch.observe(slots, loot);
        slots[19] = loot;
        batch.confirm(slots);
        assertTrue(batch.protectedSlot(19, new Item(award.components(), 3)));
        assertTrue(batch.protectedSlot(19, new Item(loot.components(), 4)));
    }

    @Test
    void observedDisappearanceRevokesAuthorizationEvenIfIdenticalRewardFillsTheSlot() {
        batch.observe(slots, loot);
        slots[19] = loot;
        batch.confirm(slots);
        slots[19] = null;
        batch.observe(slots, award);
        slots[20] = award;
        slots[19] = loot;
        batch.confirm(slots);
        assertTrue(batch.protectedSlot(19, loot));
        assertFalse(batch.protectedSlot(20, award));
    }

    @Test
    void twoIndistinguishableArrivalsOrWrongQuantitiesAreAmbiguous() {
        batch.observe(slots, loot);
        slots[19] = slots[20] = loot;
        batch.confirm(slots);
        assertFalse(batch.hasCandidates());
        batch.observe(slots, loot);
        slots[21] = new Item(loot.components(), 2);
        batch.confirm(slots);
        assertFalse(batch.hasCandidates());
    }

    @Test
    void mergingIntoAnExistingStackDoesNotAuthorizeAMatchingReward() {
        slots[12] = loot;
        batch.observe(slots, loot);
        slots[12] = new Item(loot.components(), 6);
        slots[19] = loot;
        batch.confirm(slots);
        assertFalse(batch.hasCandidates());
    }

    @Test
    void consecutiveEventsWithinOneTickConfirmTheirOwnSources() {
        batch.observe(slots, loot);
        slots[19] = loot;
        batch.observe(slots, loot);
        slots[20] = loot;
        assertTrue(batch.needsConfirmation());
        batch.confirm(slots);
        assertFalse(batch.needsConfirmation());
        assertFalse(batch.protectedSlot(19, loot));
        assertFalse(batch.protectedSlot(20, loot));
    }

    @Test
    void boundedDelayExpiresAfterQuietOrThreeWindows() {
        batch.observe(slots, loot);
        for (int tick = 1; tick < 30; tick++) {
            assertFalse(batch.tick());
            if (tick % 6 == 0) batch.observe(slots, loot);
        }
        assertTrue(batch.tick());
    }

    @Test
    void oneObservationExpiresOnTheConfiguredTick() {
        batch.observe(slots, loot);
        for (int tick = 1; tick < 10; tick++) assertFalse(batch.tick());
        assertTrue(batch.tick());
    }
}
