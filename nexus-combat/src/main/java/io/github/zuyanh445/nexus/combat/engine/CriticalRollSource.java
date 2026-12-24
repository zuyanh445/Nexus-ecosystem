package io.github.zuyanh445.nexus.combat.engine;

import io.github.zuyanh445.nexus.api.combat.DamageRequest;

/**
 * Internal critical-roll seam used by the engine and deterministic tests.
 *
 * <p>This type is implementation detail in {@code nexus-combat}; it is not a
 * public {@code nexus-api} contract. Production uses
 * {@link DeterministicCriticalRollSource}. The engine validates that a source
 * returns a finite value in {@code [0, 1)} and rejects the calculation if it
 * does not.</p>
 */
@FunctionalInterface
public interface CriticalRollSource {

    /** Returns the roll in {@code [0, 1)} for one immutable request. */
    double roll(DamageRequest request);
}
