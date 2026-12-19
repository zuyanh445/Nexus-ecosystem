package io.github.zuyanh445.nexus.api.combat;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/** Immutable, Paper-free damage input. */
public record DamageRequest(
        UUID requestId,
        DamageSource source,
        UUID targetId,
        DamageType damageType,
        double baseAmount,
        String profileId,
        Map<String, Double> context,
        DamageMitigationMode mitigationMode,
        long randomSeed) {

    private static final Pattern PROFILE_ID =
            Pattern.compile("[a-z][a-z0-9_.-]{0,63}:[a-z][a-z0-9_./-]{0,127}");
    private static final Pattern CONTEXT_KEY = Pattern.compile("[a-z][a-z0-9_.-]{0,63}");
    public static final int MAX_CONTEXT_ENTRIES = 32;
    public static final double MAX_BASE_AMOUNT = 1_000_000.0;

    public DamageRequest {
        Objects.requireNonNull(requestId, "requestId");
        Objects.requireNonNull(targetId, "targetId");
        Objects.requireNonNull(damageType, "damageType");
        Objects.requireNonNull(mitigationMode, "mitigationMode");
        if (!Double.isFinite(baseAmount) || baseAmount < 0.0 || baseAmount > MAX_BASE_AMOUNT) {
            throw new IllegalArgumentException("baseAmount must be finite and between 0 and " + MAX_BASE_AMOUNT);
        }
        profileId = profileId == null ? "nexus:default" : profileId;
        if (!PROFILE_ID.matcher(profileId).matches()) {
            throw new IllegalArgumentException("profileId must be a namespaced ID");
        }
        Objects.requireNonNull(context, "context");
        if (context.size() > MAX_CONTEXT_ENTRIES) {
            throw new IllegalArgumentException("context exceeds " + MAX_CONTEXT_ENTRIES + " entries");
        }
        for (Map.Entry<String, Double> entry : context.entrySet()) {
            if (entry.getKey() == null || !CONTEXT_KEY.matcher(entry.getKey()).matches()) {
                throw new IllegalArgumentException("invalid context key: " + entry.getKey());
            }
            Double value = entry.getValue();
            if (value == null || !Double.isFinite(value) || Math.abs(value) > MAX_BASE_AMOUNT) {
                throw new IllegalArgumentException("context values must be finite and bounded");
            }
        }
        context = Map.copyOf(context);
    }

    public static DamageRequest simple(UUID targetId, DamageType type, double amount) {
        return new DamageRequest(UUID.randomUUID(), null, targetId, type, amount,
                "nexus:default", Map.of(), DamageMitigationMode.PAPER_VANILLA, 0L);
    }
}
