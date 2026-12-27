package io.github.zuyanh445.nexus.combat.paper;

import java.util.Objects;
import java.util.UUID;

/**
 * Paper-free event attribution state for one damage application on one
 * thread.
 *
 * <p>The adapter tags its {@code DamageSource} damage context with a unique
 * application correlation id. Matching events are attributed exactly. If the
 * server strips or does not preserve the pointer, the capture falls back only
 * when exactly one uncorrelated event for the target was observed during the
 * synchronous damage call. Two or more uncorrelated target events are treated
 * as ambiguous and are never attributed to the request. This prevents a
 * nested same-entity damage event from being reported as the outer request's
 * event-adjusted amount.</p>
 */
final class DamageEventCapture {

    /** How a captured event relates to the application request. */
    enum Match {
        /** No matching event for the target was observed. */
        NONE,
        /** Exactly one event matched the correlation id. */
        EXACT,
        /** No correlated event matched, but exactly one uncorrelated target event was observed. */
        FALLBACK_UNCORRELATED,
        /** More than one candidate event was observed; attribution is not safe. */
        AMBIGUOUS
    }

    /** Immutable event snapshot used for outcome classification. */
    record Observation(boolean cancelled, double finalDamage) {
    }

    /** Immutable attribution result. */
    record Resolution(Match match, Observation observation) {
        Resolution {
            Objects.requireNonNull(match, "match");
            if ((match == Match.EXACT || match == Match.FALLBACK_UNCORRELATED)
                    && observation == null) {
                throw new IllegalArgumentException("matched resolution requires an observation");
            }
            if ((match == Match.NONE || match == Match.AMBIGUOUS) && observation != null) {
                throw new IllegalArgumentException("unmatched resolution must not carry an observation");
            }
        }
    }

    private final UUID targetId;
    private final UUID correlationId;
    private int correlatedCount;
    private Observation firstCorrelated;
    private int uncorrelatedCount;
    private Observation firstUncorrelated;

    DamageEventCapture(UUID targetId, UUID correlationId) {
        this.targetId = Objects.requireNonNull(targetId, "targetId");
        this.correlationId = Objects.requireNonNull(correlationId, "correlationId");
    }

    /** Records one observed event; events for other entities are ignored. */
    void observe(
            UUID entityId,
            UUID eventCorrelationId,
            boolean cancelled,
            double finalDamage) {
        if (!targetId.equals(entityId)) {
            return;
        }
        Observation observation = new Observation(cancelled, finalDamage);
        if (correlationId.equals(eventCorrelationId)) {
            correlatedCount++;
            if (firstCorrelated == null) {
                firstCorrelated = observation;
            }
        } else {
            uncorrelatedCount++;
            if (firstUncorrelated == null) {
                firstUncorrelated = observation;
            }
        }
    }

    /** Resolves the single safely attributable event, if one exists. */
    Resolution resolve() {
        if (correlatedCount == 1) {
            return new Resolution(Match.EXACT, firstCorrelated);
        }
        if (correlatedCount > 1) {
            return new Resolution(Match.AMBIGUOUS, null);
        }
        if (uncorrelatedCount == 1) {
            return new Resolution(Match.FALLBACK_UNCORRELATED, firstUncorrelated);
        }
        if (uncorrelatedCount > 1) {
            return new Resolution(Match.AMBIGUOUS, null);
        }
        return new Resolution(Match.NONE, null);
    }

    /** Returns a finite non-negative event final damage, or null when unusable. */
    static Double safeEventAdjustedAmount(Observation observation) {
        if (observation == null) {
            return null;
        }
        double amount = observation.finalDamage();
        if (!Double.isFinite(amount) || amount < 0.0) {
            return null;
        }
        return amount;
    }
}
