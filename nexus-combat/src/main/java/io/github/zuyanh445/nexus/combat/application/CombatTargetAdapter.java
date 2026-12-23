package io.github.zuyanh445.nexus.combat.application;

import io.github.zuyanh445.nexus.api.combat.DamageCalculation;
import io.github.zuyanh445.nexus.api.combat.DamageRequest;
import java.util.function.Consumer;

/**
 * Internal abstraction that applies a calculated request to a target.
 *
 * <p>The engine is Paper-free and talks only to this interface. The Paper
 * implementation resolves entities and applies damage on the correct Paper
 * schedulers. Implementations must not block the caller thread, must call the
 * completion callback at most once unless cancelled and must reject new work
 * after {@link #close()}.</p>
 */
public interface CombatTargetAdapter extends AutoCloseable {

    /**
     * Schedules one damage application.
     *
     * @param request immutable request
     * @param calculation immutable valid calculation
     * @param completion callback invoked when an outcome is known
     * @return a handle that cancels this application; closing is idempotent
     */
    ApplyHandle apply(
            DamageRequest request,
            DamageCalculation calculation,
            Consumer<ApplicationOutcome> completion);

    /** Cancels remaining work and releases listeners and tasks. Idempotent. */
    @Override
    void close();

    /** Cancellation handle for one scheduled application. */
    @FunctionalInterface
    interface ApplyHandle {

        /** Cancels the application; idempotent and safe when already completed. */
        void cancel();
    }
}
