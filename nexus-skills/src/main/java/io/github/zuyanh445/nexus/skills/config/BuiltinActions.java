package io.github.zuyanh445.nexus.skills.config;

import io.github.zuyanh445.nexus.api.skills.ActionRegistry;
import io.github.zuyanh445.nexus.api.skills.SkillAction;
import io.github.zuyanh445.nexus.api.skills.SkillConfigException;
import io.github.zuyanh445.nexus.api.skills.SkillContext;
import io.github.zuyanh445.nexus.api.skills.SkillDefinition;
import io.github.zuyanh445.nexus.api.skills.SkillLimits;
import io.github.zuyanh445.nexus.api.skills.SkillTarget;
import io.github.zuyanh445.nexus.skills.engine.ChainAction;
import io.github.zuyanh445.nexus.skills.engine.DelayAction;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Registers the built-in M1 action types and their strict parsers. */
public final class BuiltinActions {

    private BuiltinActions() {
    }

    public static void register(ActionRegistry registry) {
        registry.register("MESSAGE", (config, limits) -> parseMessage(config));
        registry.register("DAMAGE", (config, limits) -> parseAmount(config, amount -> context -> {
            for (SkillTarget target : context.targets()) {
                if (target.isValid() && target.isAlive()) {
                    context.environment().damage(target, amount);
                }
            }
        }));
        registry.register("HEAL", (config, limits) -> parseAmount(config, amount -> context -> {
            for (SkillTarget target : context.targets()) {
                if (target.isValid() && target.isAlive()) {
                    context.environment().heal(target, amount);
                }
            }
        }));
        registry.register("POTION", (config, limits) -> parsePotion(config));
        registry.register("PARTICLE", (config, limits) -> parseParticle(config));
        registry.register("SOUND", (config, limits) -> parseSound(config));
        registry.register("TELEPORT", (config, limits) -> parseTeleport(config));
        registry.register("DELAY", BuiltinActions::parseDelay);
        registry.register("CHAIN", (config, limits) -> parseChain(config));
    }

    private static SkillAction parseMessage(Map<String, Object> config) {
        ConfigFields.allowOnly(config, Set.of("text"));
        String text = ConfigFields.requireString(config, "text", 512);
        return context -> {
            for (SkillTarget target : context.targets()) {
                if (target.isValid() && target.isPlayer()) {
                    context.environment().sendMessage(target, text);
                }
            }
        };
    }

    @FunctionalInterface
    private interface ActionBuilder {
        SkillAction build(double amount);
    }

    private static SkillAction parseAmount(Map<String, Object> config, ActionBuilder builder) {
        ConfigFields.allowOnly(config, Set.of("amount"));
        double amount = ConfigFields.requireNumber(config, "amount", 0.01, 1_000_000.0);
        return builder.build(amount);
    }

    private static SkillAction parsePotion(Map<String, Object> config) {
        ConfigFields.allowOnly(config, Set.of("effect", "duration", "amplifier"));
        String effect = ConfigFields.requireString(config, "effect", 128);
        ConfigFields.requireKeyPattern(effect, "effect");
        int duration = ConfigFields.requireInt(config, "duration", 1, 72_000);
        int amplifier = ConfigFields.optionalInt(config, "amplifier", 0, 0, 255);
        return context -> {
            for (SkillTarget target : context.targets()) {
                if (target.isValid() && target.isAlive()) {
                    context.environment().applyPotionEffect(target, effect, duration, amplifier);
                }
            }
        };
    }

    private static SkillAction parseParticle(Map<String, Object> config) {
        ConfigFields.allowOnly(config, Set.of(
                "particle", "count", "offset-x", "offset-y", "offset-z", "speed"));
        String particle = ConfigFields.requireString(config, "particle", 64);
        if (!ConfigFields.PARTICLE_PATTERN.matcher(particle).matches()) {
            throw new SkillConfigException("particle", "must be a particle name (letters, digits and underscores)");
        }
        String normalized = particle.toUpperCase(Locale.ROOT);
        int count = ConfigFields.optionalInt(config, "count", 1, 1, 1000);
        double offsetX = ConfigFields.optionalNumber(config, "offset-x", 0.0, -16.0, 16.0);
        double offsetY = ConfigFields.optionalNumber(config, "offset-y", 0.0, -16.0, 16.0);
        double offsetZ = ConfigFields.optionalNumber(config, "offset-z", 0.0, -16.0, 16.0);
        double speed = ConfigFields.optionalNumber(config, "speed", 0.0, 0.0, 10.0);
        return context -> context.environment().spawnParticle(
                context.location(), normalized, count, offsetX, offsetY, offsetZ, speed);
    }

    private static SkillAction parseSound(Map<String, Object> config) {
        ConfigFields.allowOnly(config, Set.of("sound", "volume", "pitch"));
        String sound = ConfigFields.requireString(config, "sound", 128);
        ConfigFields.requireKeyPattern(sound, "sound");
        double volume = ConfigFields.optionalNumber(config, "volume", 1.0, 0.0, 10.0);
        double pitch = ConfigFields.optionalNumber(config, "pitch", 1.0, 0.5, 2.0);
        float volumeFloat = (float) volume;
        float pitchFloat = (float) pitch;
        return context -> context.environment().playSound(context.location(), sound, volumeFloat, pitchFloat);
    }

    private static SkillAction parseTeleport(Map<String, Object> config) {
        ConfigFields.allowOnly(config, Set.of("offset-x", "offset-y", "offset-z"));
        double offsetX = ConfigFields.optionalNumber(config, "offset-x", 0.0, -1_000_000.0, 1_000_000.0);
        double offsetY = ConfigFields.optionalNumber(config, "offset-y", 0.0, -1_000_000.0, 1_000_000.0);
        double offsetZ = ConfigFields.optionalNumber(config, "offset-z", 0.0, -1_000_000.0, 1_000_000.0);
        return context -> {
            if (offsetX == 0.0 && offsetY == 0.0 && offsetZ == 0.0) {
                return;
            }
            var destination = context.location().offset(offsetX, offsetY, offsetZ);
            for (SkillTarget target : context.targets()) {
                if (target.isValid()) {
                    context.environment().teleport(target, destination);
                }
            }
        };
    }

    private static SkillAction parseDelay(Map<String, Object> config, SkillLimits limits) {
        ConfigFields.allowOnly(config, Set.of("ticks"));
        int maxTicks = (int) Math.min(Integer.MAX_VALUE, limits.maxDelayTicks());
        int ticks = ConfigFields.requireInt(config, "ticks", 1, maxTicks);
        return new DelayAction(ticks);
    }

    private static SkillAction parseChain(Map<String, Object> config) {
        ConfigFields.allowOnly(config, Set.of("skill"));
        String skillId = ConfigFields.requireString(config, "skill", 64);
        if (!SkillDefinition.ID_PATTERN.matcher(skillId).matches()) {
            throw new SkillConfigException(
                    "skill", "must match " + SkillDefinition.ID_PATTERN.pattern());
        }
        return new ChainAction(skillId);
    }
}
