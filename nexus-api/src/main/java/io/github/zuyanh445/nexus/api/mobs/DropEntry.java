package io.github.zuyanh445.nexus.api.mobs;

/**
 * Immutable weighted drop-table entry.
 *
 * <p>{@code id} is a stable lowercase namespaced entry ID, {@code itemId} is
 * a validated vanilla item identifier in the {@code minecraft} namespace,
 * {@code weight} is finite, positive and at most {@link #MAX_WEIGHT}, and the
 * quantity range is inclusive with {@code 1 <= minQuantity <= maxQuantity <= 64}.
 * Invalid values are rejected; nothing is clamped.</p>
 *
 * @param id stable namespaced entry ID
 * @param itemId validated vanilla item identifier
 * @param weight positive finite selection weight
 * @param minQuantity inclusive minimum quantity
 * @param maxQuantity inclusive maximum quantity
 */
public record DropEntry(
        String id,
        String itemId,
        double weight,
        int minQuantity,
        int maxQuantity) {

    /** Maximum accepted weight per entry. */
    public static final double MAX_WEIGHT = 100_000.0;
    /** Minimum accepted quantity per roll. */
    public static final int MIN_QUANTITY = 1;
    /** Maximum accepted quantity per roll. */
    public static final int MAX_QUANTITY = 64;

    public DropEntry {
        MobIdentifiers.requireNamespacedId("drop entry ID", id);
        MobIdentifiers.requireItemId("itemId", itemId);
        if (!Double.isFinite(weight) || weight <= 0.0 || weight > MAX_WEIGHT) {
            throw new IllegalArgumentException(
                    "weight must be finite, greater than 0 and at most " + MAX_WEIGHT);
        }
        if (minQuantity < MIN_QUANTITY || minQuantity > MAX_QUANTITY) {
            throw new IllegalArgumentException(
                    "minQuantity must be between " + MIN_QUANTITY + " and " + MAX_QUANTITY);
        }
        if (maxQuantity < MIN_QUANTITY || maxQuantity > MAX_QUANTITY) {
            throw new IllegalArgumentException(
                    "maxQuantity must be between " + MIN_QUANTITY + " and " + MAX_QUANTITY);
        }
        if (maxQuantity < minQuantity) {
            throw new IllegalArgumentException(
                    "maxQuantity (" + maxQuantity + ") must not be less than minQuantity ("
                            + minQuantity + ")");
        }
    }
}
