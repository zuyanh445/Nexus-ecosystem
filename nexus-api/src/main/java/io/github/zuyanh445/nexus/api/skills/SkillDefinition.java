package io.github.zuyanh445.nexus.api.skills;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Immutable public representation of a validated skill definition.
 *
 * <p>The engine holds the compiled actions and conditions internally. This
 * record exposes only immutable metadata for diagnostics and integration.</p>
 *
 * @param id skill ID matching {@link #ID_PATTERN}
 * @param trigger registered trigger name
 * @param cooldownTicks cooldown in server ticks; zero means no cooldown
 * @param targetSelector registered target selector type name
 * @param conditionCount number of conditions in the skill
 * @param actionCount number of actions in the skill
 * @param source source file name for error reporting
 */
public record SkillDefinition(
        String id,
        String trigger,
        int cooldownTicks,
        String targetSelector,
        int conditionCount,
        int actionCount,
        String source) {

    /** Allowed skill ID pattern: {@code [a-z][a-z0-9-]{0,63}}. */
    public static final Pattern ID_PATTERN = Pattern.compile("[a-z][a-z0-9-]{0,63}");

    public SkillDefinition {
        Objects.requireNonNull(id, "id");
        if (!ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException(
                    "id must match " + ID_PATTERN.pattern() + ": '" + id + "'");
        }
        Objects.requireNonNull(trigger, "trigger");
        if (cooldownTicks < 0) {
            throw new IllegalArgumentException("cooldownTicks must not be negative");
        }
        Objects.requireNonNull(targetSelector, "targetSelector");
        if (conditionCount < 0) {
            throw new IllegalArgumentException("conditionCount must not be negative");
        }
        if (actionCount < 1) {
            throw new IllegalArgumentException("actionCount must be at least 1");
        }
        Objects.requireNonNull(source, "source");
    }
}
