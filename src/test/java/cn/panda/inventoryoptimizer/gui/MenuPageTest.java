package cn.panda.inventoryoptimizer.gui;

import cn.panda.inventoryoptimizer.algorithm.InventoryPlanner.Mode;
import org.junit.jupiter.api.Test;

import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class MenuPageTest {
    @Test
    void storageGridMirrorsTheActualPlayerInventory() {
        int[] grid = IntStream.range(9, 45).map(MenuPage::storageSlot).toArray();
        assertEquals(9, grid[0]);
        assertEquals(35, grid[26]);
        assertEquals(0, grid[27]);
        assertEquals(8, grid[35]);
        assertEquals(36, IntStream.of(grid).distinct().count());
    }

    @Test
    void headersAndControlRowsAreNotMappedToPlayerItems() {
        for (int raw : new int[]{-999, -1, 0, 8, 45, 53, 54}) {
            assertThrows(IllegalArgumentException.class, () -> MenuPage.storageSlot(raw));
        }
    }

    @Test
    void eachModeHasADistinctNameInTheMenuAndCommand() {
        assertEquals(Mode.values().length, java.util.Arrays.stream(Mode.values())
                .map(InventoryMenu::label).filter(name -> !name.isBlank()).distinct().count());
    }
}
