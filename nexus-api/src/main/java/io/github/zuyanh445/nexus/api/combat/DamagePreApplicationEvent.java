package io.github.zuyanh445.nexus.api.combat;

import io.github.zuyanh445.nexus.api.NexusEvent;
import java.util.Objects;

/**
 * Immutable snapshot of a valid damage calculation offered for pre-application
 * inspection.
 *
 * <p>The engine creates one instance for each application request that passed
 * calculation and mitigation-mode validation and delivers it synchronously to
 * the registered {@link PreApplicationInterceptor}s on the thread that called
 * {@link CombatApi#apply}. It is not published on the general NexusCore event
 * bus; only registered interceptors can inspect it and return a
 * {@link PreApplicationDecision}. The request and calculation are immutable,
 * so interceptors cannot mutate calculator state.</p>
 *
 * @param request original immutable request
 * @param calculation immutable valid calculation result
 */
public record DamagePreApplicationEvent(DamageRequest request, DamageCalculation calculation)
        implements NexusEvent {

    public DamagePreApplicationEvent {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(calculation, "calculation");
        if (!calculation.valid()) {
            throw new IllegalArgumentException(
                    "pre-application inspection requires a valid calculation");
        }
    }
}
