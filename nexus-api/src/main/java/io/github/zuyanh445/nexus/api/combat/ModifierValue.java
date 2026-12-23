package io.github.zuyanh445.nexus.api.combat;

/**
 * Evaluates a modifier value for one damage request.
 *
 * <p>Implementations must be pure and side-effect free: do not touch Bukkit or
 * Paper state, do not perform blocking I/O and do not call back into
 * {@link CombatApi} to submit nested damage. The engine evaluates modifiers
 * without holding internal locks, validates the returned value against the
 * operation bounds and rejects the calculation if evaluation throws or returns
 * NaN, infinity or an out-of-range value. A non-returning implementation is
 * not preempted; only its invocation count and output are bounded.</p>
 */
@FunctionalInterface
public interface ModifierValue {

    /**
     * Returns the modifier value in the operation's documented unit.
     *
     * @param request immutable request snapshot
     * @return finite bounded value in the operation's range
     */
    double evaluate(DamageRequest request);
}
