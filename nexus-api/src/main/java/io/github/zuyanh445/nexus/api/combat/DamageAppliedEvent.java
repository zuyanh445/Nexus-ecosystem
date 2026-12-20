package io.github.zuyanh445.nexus.api.combat;

import io.github.zuyanh445.nexus.api.NexusEvent;
import java.util.Objects;

/**
 * Immutable observation event published when an application attempt completes.
 *
 * <p>This event is informational only and cannot change or cancel damage.
 * The result clearly separates the calculation from the observed
 * event-adjusted amount and measured health delta. The event is delivered on
 * the thread that completes the application: the caller's thread for
 * immediate validation or capacity outcomes, the Paper entity/server thread
 * for Paper damage outcomes, and the plugin-disable thread for requests
 * failed by shutdown.</p>
 *
 * @param result immutable application outcome
 */
public record DamageAppliedEvent(DamageResult result) implements NexusEvent {

    public DamageAppliedEvent {
        Objects.requireNonNull(result, "result");
    }
}
