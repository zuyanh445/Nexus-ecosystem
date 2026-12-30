package io.github.zuyanh445.nexus.mobs.drops;

import io.github.zuyanh445.nexus.api.mobs.DropEntry;
import io.github.zuyanh445.nexus.api.mobs.DropRandomSource;
import io.github.zuyanh445.nexus.api.mobs.DropRollResult;
import io.github.zuyanh445.nexus.api.mobs.DropTable;
import io.github.zuyanh445.nexus.api.mobs.DroppedItem;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Paper-free weighted drop-table roller with injectable randomness.
 *
 * <p>Rolls use with-replacement selection: every roll independently selects
 * one entry from the full table. Entries are evaluated in the stable
 * ID-sorted order stored in {@link DropTable}. Each roll draws the random
 * source twice: first for entry selection and then for quantity selection.
 * Selection uses {@code nextDouble() * totalWeight} against cumulative entry
 * weights in sorted order; the first entry whose cumulative weight is greater
 * than the target is selected. Quantity is
 * {@code minQuantity + floor(nextDouble() * (maxQuantity - minQuantity + 1))}.
 * Empty tables and zero-roll requests return no drops without drawing
 * randomness. Invalid random output fails the roll and is never clamped.</p>
 */
public final class DropTableRoller {

    /** Maximum rolls accepted per request. */
    public static final int MAX_ROLLS = 16;

    private DropTableRoller() {
    }

    /**
     * Rolls a weighted drop table.
     *
     * @param table drop table; empty tables produce no drops
     * @param rolls number of rolls in {@code [0, 16]}
     * @param random injectable random source returning values in {@code [0, 1)}
     * @return immutable roll result with one dropped item per roll
     * @throws NullPointerException if {@code table} or {@code random} is null
     * @throws IllegalArgumentException if {@code rolls} is outside {@code [0, 16]}
     * @throws IllegalStateException if the random source returns an invalid value
     */
    public static DropRollResult roll(DropTable table, int rolls, DropRandomSource random) {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(random, "random");
        if (rolls < 0 || rolls > MAX_ROLLS) {
            throw new IllegalArgumentException(
                    "rolls must be between 0 and " + MAX_ROLLS + ": " + rolls);
        }
        List<DropEntry> entries = table.entries();
        double totalWeight = table.totalWeight();
        if (rolls == 0 || entries.isEmpty() || totalWeight == 0.0) {
            return DropRollResult.empty();
        }
        List<DroppedItem> drops = new ArrayList<>(rolls);
        for (int roll = 0; roll < rolls; roll++) {
            double selection = nextUnit(random);
            double target = selection * totalWeight;
            double cumulative = 0.0;
            DropEntry selected = entries.get(entries.size() - 1);
            for (DropEntry entry : entries) {
                cumulative += entry.weight();
                if (target < cumulative) {
                    selected = entry;
                    break;
                }
            }
            double quantityRoll = nextUnit(random);
            int span = selected.maxQuantity() - selected.minQuantity() + 1;
            int quantity = selected.minQuantity()
                    + (int) Math.floor(quantityRoll * span);
            if (quantity > selected.maxQuantity()) {
                quantity = selected.maxQuantity();
            }
            drops.add(new DroppedItem(selected.id(), selected.itemId(), quantity));
        }
        return new DropRollResult(drops);
    }

    private static double nextUnit(DropRandomSource random) {
        double value = random.nextDouble();
        if (!Double.isFinite(value) || value < 0.0 || value >= 1.0) {
            throw new IllegalStateException(
                    "Drop random source must return a finite value in [0, 1): " + value);
        }
        return value;
    }
}
