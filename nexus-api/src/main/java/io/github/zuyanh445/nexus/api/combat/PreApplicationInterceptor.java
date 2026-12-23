package io.github.zuyanh445.nexus.api.combat;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Immutable pre-application interceptor with a deterministic evaluation order.
 *
 * <p>The engine evaluates matching interceptors for one application request in
 * ascending {@code priority}, then ascending namespaced {@code id}. The first
 * interceptor that returns a veto stops evaluation; later interceptors are not
 * called. All interceptors are synchronous and run on the thread that called
 * {@link CombatApi#apply}, before any target adapter or Paper damage call.
 * Interceptor exceptions, null decisions and decisions whose elapsed time
 * exceeds {@link CombatApi#PRE_APPLICATION_DECISION_ELAPSED_LIMIT_MILLIS} fail
 * closed with a {@code FAILED} result and no damage is applied. The elapsed
 * time is checked only before and after a handler returns; it is not a timeout
 * and cannot interrupt a blocked handler. Keep handlers fast and non-blocking
 * because they run on the caller thread, which can be a Paper scheduler
 * thread.</p>
 *
 * @param id stable namespaced interceptor ID
 * @param priority ordering priority; lower values are evaluated first
 * @param handler decision handler; must be non-null
 */
public record PreApplicationInterceptor(String id, int priority, Handler handler) {

    /** Decision handler invoked once per application request. */
    @FunctionalInterface
    public interface Handler {

        /**
         * Inspects an immutable pre-application snapshot and returns a
         * decision. Must not block, sleep or access Paper state off-thread.
         */
        PreApplicationDecision inspect(DamagePreApplicationEvent event);
    }

    private static final Pattern NAMESPACED_ID =
            Pattern.compile("[a-z][a-z0-9_.-]{0,63}:[a-z][a-z0-9_./-]{0,127}");

    public PreApplicationInterceptor {
        Objects.requireNonNull(id, "id");
        if (!NAMESPACED_ID.matcher(id).matches()) {
            throw new IllegalArgumentException(
                    "interceptor id must be a lowercase namespaced ID: '" + id + "'");
        }
        Objects.requireNonNull(handler, "handler");
    }
}
