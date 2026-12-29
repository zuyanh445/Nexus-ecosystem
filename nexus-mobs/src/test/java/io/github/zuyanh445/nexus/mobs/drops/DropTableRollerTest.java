package io.github.zuyanh445.nexus.mobs.drops;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.mobs.DropEntry;
import io.github.zuyanh445.nexus.api.mobs.DropRandomSource;
import io.github.zuyanh445.nexus.api.mobs.DropRollResult;
import io.github.zuyanh445.nexus.api.mobs.DropTable;
import io.github.zuyanh445.nexus.api.mobs.DroppedItem;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class DropTableRollerTest {

    private static final class SequenceRandom implements DropRandomSource {
        private final double[] values;
        private int index;

        private SequenceRandom(double... values) {
            this.values = values;
        }

        @Override
        public double nextDouble() {
            if (index >= values.length) {
                throw new IllegalStateException("Test random sequence exhausted");
            }
            return values[index++];
        }

        private int consumed() {
            return index;
        }
    }

    private static DropEntry entry(String id, double weight, int min, int max) {
        return new DropEntry(id, "minecraft:bone", weight, min, max);
    }

    private static DropTable table(DropEntry... entries) {
        return new DropTable(List.of(entries));
    }

    @Test
    void selectsByCumulativeWeightInStableIdOrderWithReplacement() {
        DropTable forward = table(
                entry("example:b", 1.0, 1, 1),
                entry("example:a", 3.0, 1, 1));
        DropTable reversed = table(
                entry("example:a", 3.0, 1, 1),
                entry("example:b", 1.0, 1, 1));
        assertEquals(List.of("example:a", "example:b"),
                forward.entries().stream().map(DropEntry::id).toList());
        assertEquals(forward, reversed);

        double[] rolls = {0.0, 0.0, 0.74, 0.0, 0.75, 0.0, 0.999999, 0.0};
        SequenceRandom forwardRandom = new SequenceRandom(rolls);
        DropRollResult forwardResult = DropTableRoller.roll(forward, 4, forwardRandom);
        assertEquals(List.of("example:a", "example:a", "example:b", "example:b"),
                forwardResult.drops().stream().map(DroppedItem::entryId).toList());
        assertTrue(forwardResult.drops().stream()
                .allMatch(item -> item.itemId().equals("minecraft:bone") && item.quantity() == 1));
        assertEquals(8, forwardRandom.consumed());

        SequenceRandom reversedRandom = new SequenceRandom(rolls);
        assertEquals(forwardResult, DropTableRoller.roll(reversed, 4, reversedRandom));
    }

    @Test
    void resultsDoNotDependOnInputIterationOrder() {
        DropTable first = table(
                entry("example:a", 1.0, 1, 2),
                entry("example:b", 2.0, 1, 2),
                entry("example:c", 3.0, 1, 2));
        DropTable second = table(
                entry("example:c", 3.0, 1, 2),
                entry("example:b", 2.0, 1, 2),
                entry("example:a", 1.0, 1, 2));
        double[] rolls = {
                0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9, 0.05,
                0.15, 0.25, 0.35, 0.45, 0.55, 0.65};
        DropRollResult firstResult =
                DropTableRoller.roll(first, 8, new SequenceRandom(rolls));
        DropRollResult secondResult =
                DropTableRoller.roll(second, 8, new SequenceRandom(rolls));
        assertEquals(firstResult, secondResult);
        assertEquals(8, firstResult.drops().size());
    }

    @Test
    void selectionBoundaryUsesFirstEntryWhoseCumulativeWeightExceedsTarget() {
        DropTable table = table(
                entry("example:a", 1.0, 1, 1),
                entry("example:b", 1.0, 1, 1));
        SequenceRandom random = new SequenceRandom(0.499999, 0.0, 0.5, 0.0);
        DropRollResult result = DropTableRoller.roll(table, 2, random);
        assertEquals(List.of("example:a", "example:b"),
                result.drops().stream().map(DroppedItem::entryId).toList());
    }

    @Test
    void quantitySelectionIsInclusiveDeterministicAndBounded() {
        DropTable table = table(entry("example:a", 1.0, 2, 4));
        SequenceRandom random = new SequenceRandom(
                0.0, 0.0,
                0.0, 0.3334,
                0.0, 0.6667,
                0.0, 0.999999);
        DropRollResult result = DropTableRoller.roll(table, 4, random);
        assertEquals(List.of(2, 3, 4, 4),
                result.drops().stream().map(DroppedItem::quantity).toList());
        assertEquals(8, random.consumed());

        DropTable fixed = table(entry("example:fixed", 1.0, 5, 5));
        DropRollResult fixedResult = DropTableRoller.roll(
                fixed, 2, new SequenceRandom(0.0, 0.0, 0.0, 0.999999));
        assertTrue(fixedResult.drops().stream().allMatch(item -> item.quantity() == 5));
    }

    @Test
    void emptyTableAndZeroRollsProduceNoDropsWithoutDrawingRandomness() {
        SequenceRandom emptyRandom = new SequenceRandom();
        DropRollResult emptyResult =
                DropTableRoller.roll(DropTable.EMPTY, 5, emptyRandom);
        assertTrue(emptyResult.drops().isEmpty());
        assertEquals(0, emptyRandom.consumed());

        SequenceRandom zeroRandom = new SequenceRandom();
        DropRollResult zeroResult = DropTableRoller.roll(
                table(entry("example:a", 1.0, 1, 1)), 0, zeroRandom);
        assertTrue(zeroResult.drops().isEmpty());
        assertEquals(0, zeroRandom.consumed());
    }

    @Test
    void supportsUpToSixteenRollsAndSixtyFourEntries() {
        List<DropEntry> entries = new ArrayList<>();
        for (int index = 0; index < DropTable.MAX_ENTRIES; index++) {
            entries.add(new DropEntry(
                    "example:d%02d".formatted(index), "minecraft:bone", 1.0, 1, 1));
        }
        DropTable table = new DropTable(entries);
        double[] values = new double[DropTableRoller.MAX_ROLLS * 2];
        DropRollResult result =
                DropTableRoller.roll(table, DropTableRoller.MAX_ROLLS, new SequenceRandom(values));
        assertEquals(DropTableRoller.MAX_ROLLS, result.drops().size());
        assertTrue(result.drops().stream()
                .allMatch(item -> item.entryId().equals("example:d00")));
    }

    @Test
    void rejectsInvalidRollCountsAndNullArguments() {
        DropTable table = table(entry("example:a", 1.0, 1, 1));
        DropRandomSource random = new SequenceRandom();
        assertThrows(IllegalArgumentException.class, () -> DropTableRoller.roll(table, -1, random));
        assertThrows(IllegalArgumentException.class, () -> DropTableRoller.roll(table, 17, random));
        assertEquals(16, DropTableRoller.roll(
                table, 16, new SequenceRandom(new double[32])).drops().size());
        assertThrows(NullPointerException.class, () -> DropTableRoller.roll(null, 1, random));
        assertThrows(NullPointerException.class, () -> DropTableRoller.roll(table, 1, null));
    }

    @Test
    void rejectsInvalidRandomValuesInsteadOfClamping() {
        DropTable table = table(entry("example:a", 1.0, 1, 1));
        double[] invalid = {Double.NaN, Double.POSITIVE_INFINITY, -0.1, 1.0};
        for (double value : invalid) {
            IllegalStateException error = assertThrows(IllegalStateException.class,
                    () -> DropTableRoller.roll(table, 1, new SequenceRandom(value)),
                    "value " + value);
            assertTrue(error.getMessage().contains("[0, 1)"), error.getMessage());
        }
        assertThrows(IllegalStateException.class, () -> DropTableRoller.roll(
                table, 1, new SequenceRandom(0.0, 1.0)));
        assertThrows(IllegalStateException.class, () -> DropTableRoller.roll(
                table, 1, new SequenceRandom(Double.NaN, 0.0)));
    }

    @Test
    void handlesMaximumWeightAndNearOneSelectionFinite() {
        DropEntry heavy = new DropEntry(
                "example:heavy", "minecraft:diamond", DropEntry.MAX_WEIGHT, 1, 64);
        DropTable table = table(heavy);
        assertEquals(DropEntry.MAX_WEIGHT, table.totalWeight());
        DropRollResult result = DropTableRoller.roll(
                table, 1, new SequenceRandom(0.9999999999999999, 0.0));
        assertEquals(1, result.drops().size());
        assertEquals("example:heavy", result.drops().get(0).entryId());
        assertEquals("minecraft:diamond", result.drops().get(0).itemId());
        assertEquals(1, result.drops().get(0).quantity());
    }
}
