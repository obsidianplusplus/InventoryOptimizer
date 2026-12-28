package cn.panda.inventoryoptimizer.gui;

import cn.panda.inventoryoptimizer.algorithm.InventoryPlanner.Mode;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Map;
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

    @Test
    void tooltipShowsTheFullQuantityEvenWhenIconCannot() {
        assertTrue(ItemSummary.quantity(99, 2).contains("99"));
        assertTrue(ItemSummary.quantity(99, 2).contains("#2"));
        assertFalse(ItemSummary.quantity(1, 0).contains("#"));
    }

    @Test
    void tooltipKeepsEnchantmentLevelsAndCustomNamespacesWithinFourLines() {
        var lines = new ArrayList<String>();
        ItemSummary.addEnchants(lines, Map.<Keyed, Integer>of(
                () -> NamespacedKey.minecraft("silk_touch"), 1,
                () -> NamespacedKey.minecraft("unbreaking"), 3,
                () -> NamespacedKey.minecraft("efficiency"), 5,
                () -> NamespacedKey.fromString("custom:efficiency"), 2));
        assertEquals(4, lines.size());
        assertTrue(lines.get(0).endsWith("custom:efficiency 2"));
        assertTrue(lines.get(1).endsWith("efficiency 5"));
        assertTrue(lines.get(2).endsWith("silk_touch 1"));
        assertTrue(lines.get(3).contains("另有 1 项"));
    }

    @Test
    void variantsFollowSourceSlotsAndIgnoreQuantity() {
        // 仅替代需要服务端组件注册表的 isSimilar，数量仍使用真实的 ItemStack。
        class Tagged extends ItemStack {
            final String tag;

            Tagged(Material type, int count, String tag) {
                super(type, count);
                this.tag = tag;
            }

            @Override
            public boolean isSimilar(ItemStack other) {
                return other instanceof Tagged that && getType() == that.getType() && tag.equals(that.tag);
            }
        }
        var items = new ItemStack[]{
                new Tagged(Material.EMERALD, 3, "pickup"), null, new Tagged(Material.DIRT, 1, "plain"),
                new Tagged(Material.EMERALD, 32, "reward"), new Tagged(Material.EMERALD, 20, "pickup"),
                new Tagged(Material.DIRT, 64, "plain"), new Tagged(Material.EMERALD, 10, "reward")
        };
        int[] variants = ItemSummary.variants(items);
        assertArrayEquals(new int[]{1, 0, 0, 2, 1, 0, 2}, variants);
        assertEquals(32, items[3].getAmount());
        assertEquals(20, items[4].getAmount());
    }
}
