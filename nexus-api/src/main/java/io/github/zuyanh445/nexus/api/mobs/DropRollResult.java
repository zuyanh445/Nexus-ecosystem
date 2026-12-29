package io.github.zuyanh445.nexus.api.mobs;

import java.util.List;
import java.util.Objects;

/**
 * Immutable result of rolling a drop table.
 *
 * <p>{@code drops} contains one entry per roll in roll order. With-replacement
 * selection can return the same drop entry more than once. An empty list means
 * the table was empty or zero rolls were requested.</p>
 *
 * @param drops immutable dropped items in roll order
 */
public record DropRollResult(List<DroppedItem> drops) {

    public DropRollResult {
        Objects.requireNonNull(drops, "drops");
        drops = List.copyOf(drops);
    }

    /** Returns an empty roll result. */
    public static DropRollResult empty() {
        return new DropRollResult(List.of());
    }
}
