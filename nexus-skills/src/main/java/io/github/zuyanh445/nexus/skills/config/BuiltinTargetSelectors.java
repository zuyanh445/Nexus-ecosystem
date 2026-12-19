package io.github.zuyanh445.nexus.skills.config;

import io.github.zuyanh445.nexus.api.skills.SkillLimits;
import io.github.zuyanh445.nexus.api.skills.SkillTarget;
import io.github.zuyanh445.nexus.api.skills.TargetSelector;
import io.github.zuyanh445.nexus.api.skills.TargetSelectorRegistry;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Registers the built-in M1 target selectors and their strict parsers. */
public final class BuiltinTargetSelectors {

    private BuiltinTargetSelectors() {
    }

    public static void register(TargetSelectorRegistry registry) {
        registry.register("SELF", (config, limits) -> {
            ConfigFields.allowOnly(config, Set.of());
            return context -> context.caster().map(List::of).orElse(List.of());
        });
        registry.register("TARGET", (config, limits) -> {
            ConfigFields.allowOnly(config, Set.of());
            return context -> List.copyOf(context.targets());
        });
        registry.register("NEARBY_ENTITIES", (config, limits) -> parseNearby(config, false, limits));
        registry.register("PLAYERS_NEARBY", (config, limits) -> parseNearby(config, true, limits));
    }

    private static TargetSelector parseNearby(
            Map<String, Object> config, boolean playersOnly, SkillLimits limits) {
        ConfigFields.allowOnly(config, Set.of("radius", "limit"));
        double radius = ConfigFields.requireNumber(config, "radius", 0.5, 64.0);
        int maxLimit = limits.maxTargetsPerSelector();
        int defaultLimit = Math.min(10, maxLimit);
        int limit = ConfigFields.optionalInt(config, "limit", defaultLimit, 1, maxLimit);
        return context -> context.environment().nearbyTargets(
                context.location(),
                radius,
                limit,
                playersOnly,
                context.caster().map(SkillTarget::id).orElse(null));
    }
}
