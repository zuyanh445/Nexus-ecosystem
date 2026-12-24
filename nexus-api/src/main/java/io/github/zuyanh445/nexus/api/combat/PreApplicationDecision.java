package io.github.zuyanh445.nexus.api.combat;

/**
 * Immutable decision returned by a pre-application interceptor.
 *
 * <p>An allowed decision lets the application continue to the target adapter.
 * A veto stops the application before any adapter or Paper damage call. A
 * veto must carry a non-blank reason so the {@code VETOED} result is
 * explainable; an allowed decision must not carry a reason.</p>
 *
 * @param allowed true to allow application, false to veto it
 * @param reason empty for an allowed decision; non-blank veto reason otherwise
 */
public record PreApplicationDecision(boolean allowed, String reason) {

    public PreApplicationDecision {
        reason = reason == null ? "" : reason;
        if (allowed && !reason.isEmpty()) {
            throw new IllegalArgumentException(
                    "allowed pre-application decision must not include a reason");
        }
        if (!allowed && reason.isBlank()) {
            throw new IllegalArgumentException(
                    "veto pre-application decision requires a non-blank reason");
        }
    }

    /** Returns the shared allow decision. */
    public static PreApplicationDecision allow() {
        return new PreApplicationDecision(true, "");
    }

    /**
     * Creates a veto decision with the given reason.
     *
     * @throws IllegalArgumentException if {@code reason} is null or blank
     */
    public static PreApplicationDecision veto(String reason) {
        return new PreApplicationDecision(false, reason);
    }
}
