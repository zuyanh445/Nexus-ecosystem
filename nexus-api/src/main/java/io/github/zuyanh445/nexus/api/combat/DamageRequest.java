package io.github.zuyanh445.nexus.api.combat;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Immutable, Paper-free damage request.
 *
 * <p>The constructor rejects missing required fields, invalid identifiers,
 * unsupported numeric values (NaN, infinity, negative or oversized damage),
 * context maps larger than {@link #MAX_CONTEXT_ENTRIES} and context values
 * that are not finite and bounded. Source attribution fields are optional. A
 * null {@code profileId} selects {@link #DEFAULT_PROFILE_ID}. The context map
 * is copied defensively and only holds scalar {@code String -> Double}
 * entries; live Bukkit or Paper objects can never be stored here.</p>
 *
 * @param requestId unique request identifier
 * @param sourceActorId optional source actor UUID
 * @param sourceEntityId optional source entity UUID
 * @param sourceModule optional lowercase namespaced source module/key
 * @param targetId target entity UUID
 * @param damageType damage type
 * @param baseAmount finite non-negative base damage in {@code [0, 1_000_000]}
 * @param profileId target profile ID; null selects {@code nexus:default}
 * @param context immutable scalar context map
 * @param mitigationMode explicit mitigation/application mode
 * @param penetration finite armor and resistance penetration; never null
 * @param critical optional critical override; null inherits the profile critical configuration
 */
public record DamageRequest(
        UUID requestId,
        UUID sourceActorId,
        UUID sourceEntityId,
        String sourceModule,
        UUID targetId,
        DamageType damageType,
        double baseAmount,
        String profileId,
        Map<String, Double> context,
        DamageMitigationMode mitigationMode,
        Penetration penetration,
        CriticalStrike critical) {

    /** Default profile ID used when no profile is supplied. */
    public static final String DEFAULT_PROFILE_ID = "nexus:default";
    /** Maximum context entries accepted per request. */
    public static final int MAX_CONTEXT_ENTRIES = 32;
    /** Maximum base damage and hard ceiling for all calculated amounts. */
    public static final double MAX_BASE_AMOUNT = 1_000_000.0;
    /** Maximum absolute context scalar value. */
    public static final double MAX_CONTEXT_VALUE = 1_000_000.0;

    private static final Pattern NAMESPACED_ID =
            Pattern.compile("[a-z][a-z0-9_.-]{0,63}:[a-z][a-z0-9_./-]{0,127}");
    private static final Pattern CONTEXT_KEY = Pattern.compile("[a-z][a-z0-9_.-]{0,63}");

    public DamageRequest {
        Objects.requireNonNull(requestId, "requestId");
        Objects.requireNonNull(targetId, "targetId");
        Objects.requireNonNull(damageType, "damageType");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(mitigationMode, "mitigationMode");
        Objects.requireNonNull(penetration, "penetration");
        if (!Double.isFinite(baseAmount) || baseAmount < 0.0 || baseAmount > MAX_BASE_AMOUNT) {
            throw new IllegalArgumentException(
                    "baseAmount must be finite and between 0 and " + MAX_BASE_AMOUNT);
        }
        if (sourceModule != null && !NAMESPACED_ID.matcher(sourceModule).matches()) {
            throw new IllegalArgumentException(
                    "sourceModule must be a lowercase namespaced ID: '" + sourceModule + "'");
        }
        profileId = profileId == null ? DEFAULT_PROFILE_ID : profileId;
        if (!NAMESPACED_ID.matcher(profileId).matches()) {
            throw new IllegalArgumentException(
                    "profileId must be a lowercase namespaced ID: '" + profileId + "'");
        }
        if (context.size() > MAX_CONTEXT_ENTRIES) {
            throw new IllegalArgumentException(
                    "context exceeds maximum of " + MAX_CONTEXT_ENTRIES + " entries");
        }
        for (Map.Entry<String, Double> entry : context.entrySet()) {
            String key = entry.getKey();
            if (key == null || !CONTEXT_KEY.matcher(key).matches()) {
                throw new IllegalArgumentException(
                        "context key must match " + CONTEXT_KEY.pattern() + ": '" + key + "'");
            }
            Double value = entry.getValue();
            if (value == null || !Double.isFinite(value) || Math.abs(value) > MAX_CONTEXT_VALUE) {
                throw new IllegalArgumentException(
                        "context value for '" + key + "' must be finite and within ±" + MAX_CONTEXT_VALUE);
            }
        }
        context = Map.copyOf(context);
    }

    /**
     * Creates a request with the pre-critical constructor contract: no
     * penetration and critical inherited from the profile.
     */
    public DamageRequest(
            UUID requestId,
            UUID sourceActorId,
            UUID sourceEntityId,
            String sourceModule,
            UUID targetId,
            DamageType damageType,
            double baseAmount,
            String profileId,
            Map<String, Double> context,
            DamageMitigationMode mitigationMode) {
        this(requestId, sourceActorId, sourceEntityId, sourceModule, targetId, damageType,
                baseAmount, profileId, context, mitigationMode, Penetration.NONE, null);
    }

    /** Creates a request with explicit penetration and profile-inherited critical configuration. */
    public DamageRequest(
            UUID requestId,
            UUID sourceActorId,
            UUID sourceEntityId,
            String sourceModule,
            UUID targetId,
            DamageType damageType,
            double baseAmount,
            String profileId,
            Map<String, Double> context,
            DamageMitigationMode mitigationMode,
            Penetration penetration) {
        this(requestId, sourceActorId, sourceEntityId, sourceModule, targetId, damageType,
                baseAmount, profileId, context, mitigationMode, penetration, null);
    }

    /** Creates a request with generated ID, no source, default profile and empty context. */
    public static DamageRequest simple(
            UUID targetId, DamageType damageType, double baseAmount, DamageMitigationMode mitigationMode) {
        return new DamageRequest(
                UUID.randomUUID(), null, null, null, targetId, damageType, baseAmount,
                DEFAULT_PROFILE_ID, Map.of(), mitigationMode, Penetration.NONE, null);
    }

    /** Creates a request with generated ID, no source, default profile, empty context, penetration and critical. */
    public static DamageRequest simple(
            UUID targetId,
            DamageType damageType,
            double baseAmount,
            DamageMitigationMode mitigationMode,
            Penetration penetration,
            CriticalStrike critical) {
        return new DamageRequest(
                UUID.randomUUID(), null, null, null, targetId, damageType, baseAmount,
                DEFAULT_PROFILE_ID, Map.of(), mitigationMode, penetration, critical);
    }

    /** Creates a PAPER_VANILLA request with generated ID and default profile/context. */
    public static DamageRequest simple(UUID targetId, DamageType damageType, double baseAmount) {
        return simple(targetId, damageType, baseAmount, DamageMitigationMode.PAPER_VANILLA);
    }
}
