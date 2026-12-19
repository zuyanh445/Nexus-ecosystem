package io.github.zuyanh445.nexus.skills.config;

import io.github.zuyanh445.nexus.api.skills.ConditionRegistry;
import io.github.zuyanh445.nexus.api.skills.SkillAction;
import io.github.zuyanh445.nexus.api.skills.SkillCondition;
import io.github.zuyanh445.nexus.api.skills.SkillTarget;
import java.util.Map;
import java.util.Set;

/** Registers the built-in M1 condition types and their strict parsers. */
public final class BuiltinConditions {

    private BuiltinConditions() {
    }

    public static void register(ConditionRegistry registry) {
        registry.register("ALWAYS", (config, limits) -> {
            ConfigFields.allowOnly(config, Set.of());
            return context -> true;
        });
        registry.register("CHANCE", (config, limits) -> {
            ConfigFields.allowOnly(config, Set.of("chance"));
            double chance = ConfigFields.requireNumber(config, "chance", 0.0, 1.0);
            return context -> {
                if (chance <= 0.0) {
                    return false;
                }
                if (chance >= 1.0) {
                    return true;
                }
                return context.random().nextDouble() < chance;
            };
        });
        registry.register("TARGET_EXISTS", (config, limits) -> {
            ConfigFields.allowOnly(config, Set.of());
            return context -> !context.targets().isEmpty();
        });
        registry.register("HEALTH_BELOW", (config, limits) -> parseHealthBelow(config));
        registry.register("HEALTH_ABOVE", (config, limits) -> parseHealthAbove(config));
    }

    private static SkillCondition parseHealthBelow(Map<String, Object> config) {
        ConfigFields.allowOnly(config, Set.of("health"));
        double threshold = ConfigFields.requireNumber(config, "health", 0.01, 1_000_000.0);
        return context -> anyTargetMatches(context, threshold, true);
    }

    private static SkillCondition parseHealthAbove(Map<String, Object> config) {
        ConfigFields.allowOnly(config, Set.of("health"));
        double threshold = ConfigFields.requireNumber(config, "health", 0.01, 1_000_000.0);
        return context -> anyTargetMatches(context, threshold, false);
    }

    private static boolean anyTargetMatches(
            io.github.zuyanh445.nexus.api.skills.SkillContext context, double threshold, boolean below) {
        for (SkillTarget target : context.targets()) {
            if (!target.isValid() || !target.isAlive()) {
                continue;
            }
            double health = target.health();
            if (below ? health < threshold : health > threshold) {
                return true;
            }
        }
        return false;
    }
}
