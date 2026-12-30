package io.github.zuyanh445.nexus.api.mobs;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable weighted drop table.
 *
 * <p>Entries are copied, sorted by stable entry ID and stored in a stable
 * order so selection never depends on authoring or map iteration order. The
 * table accepts at most {@link #MAX_ENTRIES} entries with unique IDs and a
 * finite total weight of at most {@link #MAX_TOTAL_WEIGHT}. An empty table is
 * valid and produces no drops. Because every entry weight must be positive, a
 * non-empty table always has a positive total weight.</p>
 *
 * @param entries immutable entries sorted by stable entry ID
 */
public record DropTable(List<DropEntry> entries) {

    /** Maximum number of entries in one drop table. */
    public static final int MAX_ENTRIES = 64;
    /** Maximum finite total weight of one drop table. */
    public static final double MAX_TOTAL_WEIGHT = 1_000_000.0;

    /** Empty drop table that produces no drops. */
    public static final DropTable EMPTY = new DropTable(List.of());

    public DropTable {
        Objects.requireNonNull(entries, "entries");
        if (entries.size() > MAX_ENTRIES) {
            throw new IllegalArgumentException(
                    "drop table exceeds maximum of " + MAX_ENTRIES + " entries");
        }
        List<DropEntry> copy = new ArrayList<>(entries.size());
        Set<String> ids = new HashSet<>();
        for (DropEntry entry : entries) {
            DropEntry current = Objects.requireNonNull(entry, "drop entry");
            if (!ids.add(current.id())) {
                throw new IllegalArgumentException("duplicate drop entry ID: '" + current.id() + "'");
            }
            copy.add(current);
        }
        copy.sort(Comparator.comparing(DropEntry::id));
        double total = 0.0;
        for (DropEntry entry : copy) {
            total += entry.weight();
            if (!Double.isFinite(total) || total > MAX_TOTAL_WEIGHT) {
                throw new IllegalArgumentException(
                        "drop table total weight must be finite and at most " + MAX_TOTAL_WEIGHT);
            }
        }
        entries = Collections.unmodifiableList(copy);
    }

    /** Returns the finite total weight of this table; zero for an empty table. */
    public double totalWeight() {
        double total = 0.0;
        for (DropEntry entry : entries) {
            total += entry.weight();
        }
        return total;
    }

    /** Returns true when this table has no entries. */
    public boolean isEmpty() {
        return entries.isEmpty();
    }
}
