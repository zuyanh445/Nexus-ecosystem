package io.github.zuyanh445.nexus.api.mobs;

/**
 * Injectable random source for deterministic weighted drop-table rolls.
 *
 * <p>{@link #nextDouble()} must return a finite value in {@code [0, 1)}.
 * The drop roller calls it twice per roll: first to select an entry, then to
 * select a quantity inside the selected entry's inclusive quantity range.
 * Invalid output is rejected and fails the roll instead of being clamped.</p>
 */
@FunctionalInterface
public interface DropRandomSource {

    /** Returns the next finite random value in {@code [0, 1)}. */
    double nextDouble();
}
