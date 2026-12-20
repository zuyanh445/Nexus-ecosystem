package io.github.zuyanh445.nexus.api.combat;

import io.github.zuyanh445.nexus.api.NexusEvent;
import java.util.Objects;

/**
 * Immutable observation event published after a damage calculation.
 *
 * <p>This event is informational only. NexusCore's event bus is synchronous
 * and has no cancellation or priority semantics, so this event cannot change
 * damage. Cancellation and modification stay in Paper's
 * {@code EntityDamageEvent} layer. The event is delivered on the thread that
 * ran the calculation (the caller thread for {@link CombatApi#calculate} and
 * for the calculation phase of {@link CombatApi#apply}).</p>
 *
 * @param request original immutable request
 * @param calculation immutable calculation result, which may be rejected
 */
public record DamageCalculationEvent(DamageRequest request, DamageCalculation calculation)
        implements NexusEvent {

    public DamageCalculationEvent {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(calculation, "calculation");
    }
}
