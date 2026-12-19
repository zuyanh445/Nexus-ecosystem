package io.github.zuyanh445.nexus.api.skills;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Immutable request to execute a skill through {@link SkillsApi#invoke}.
 *
 * <p>Entities are referenced by UUID and resolved on the server thread when the
 * execution starts. The engine checks {@code targetIds().size()} against
 * {@link SkillLimits#maxTargetsPerSelector()} before resolving the caster or
 * any target UUID; oversized lists fail with
 * {@link SkillExecutionResult.Status#FAILED} without partial resolution. For
 * valid lists, missing or invalid entities are ignored and duplicate UUIDs are
 * deduplicated, which makes delayed execution safe when a target logs out or
 * dies. Variables are limited to plain scalar values: string, boolean, integer,
 * long, double or float.</p>
 *
 * @param executionId optional caller-supplied execution ID for cancellation;
 *     the engine generates a UUID when null
 * @param skillId ID of the skill to run
 * @param trigger trigger name the skill must be registered for
 * @param casterId optional caster entity UUID
 * @param targetIds explicit target entity UUIDs for the TARGET selector; raw
 *     list size must not exceed {@link SkillLimits#maxTargetsPerSelector()}
 * @param location optional execution location; derived from the caster when null
 * @param variables immutable restricted variables visible to extensions
 */
public record SkillInvocation(
        String executionId,
        String skillId,
        String trigger,
        UUID casterId,
        List<UUID> targetIds,
        SkillLocation location,
        Map<String, Object> variables) {

    /** Default trigger name for direct API invocations. */
    public static final String DEFAULT_TRIGGER = "MANUAL";

    private static final Pattern TRIGGER_PATTERN = Pattern.compile("[A-Z][A-Z0-9_]{0,63}");
    private static final Pattern EXECUTION_ID_PATTERN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,63}");
    private static final Pattern VARIABLE_KEY_PATTERN = Pattern.compile("[a-z][a-z0-9_-]{0,63}");

    public SkillInvocation {
        Objects.requireNonNull(skillId, "skillId");
        if (!SkillDefinition.ID_PATTERN.matcher(skillId).matches()) {
            throw new IllegalArgumentException(
                    "skillId must match " + SkillDefinition.ID_PATTERN.pattern() + ": '" + skillId + "'");
        }
        Objects.requireNonNull(trigger, "trigger");
        if (!TRIGGER_PATTERN.matcher(trigger).matches()) {
            throw new IllegalArgumentException(
                    "trigger must match " + TRIGGER_PATTERN.pattern() + ": '" + trigger + "'");
        }
        if (executionId != null && !EXECUTION_ID_PATTERN.matcher(executionId).matches()) {
            throw new IllegalArgumentException(
                    "executionId must match " + EXECUTION_ID_PATTERN.pattern() + ": '" + executionId + "'");
        }
        targetIds = List.copyOf(Objects.requireNonNull(targetIds, "targetIds"));
        variables = copyVariables(variables);
    }

    /** Creates a manual-trigger invocation with no variables and a generated execution ID. */
    public SkillInvocation(String skillId, UUID casterId, List<UUID> targetIds, SkillLocation location) {
        this(null, skillId, DEFAULT_TRIGGER, casterId, targetIds, location, Map.of());
    }

    /** Creates an invocation with a generated execution ID. */
    public SkillInvocation(
            String skillId,
            String trigger,
            UUID casterId,
            List<UUID> targetIds,
            SkillLocation location,
            Map<String, Object> variables) {
        this(null, skillId, trigger, casterId, targetIds, location, variables);
    }

    /** Returns a copy with the given execution ID. */
    public SkillInvocation withExecutionId(String newExecutionId) {
        return new SkillInvocation(newExecutionId, skillId, trigger, casterId, targetIds, location, variables);
    }

    /** Returns a copy with a different trigger name. */
    public SkillInvocation withTrigger(String newTrigger) {
        return new SkillInvocation(executionId, skillId, newTrigger, casterId, targetIds, location, variables);
    }

    private static Map<String, Object> copyVariables(Map<String, Object> variables) {
        Objects.requireNonNull(variables, "variables");
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : variables.entrySet()) {
            String key = Objects.requireNonNull(entry.getKey(), "variable key");
            if (!VARIABLE_KEY_PATTERN.matcher(key).matches()) {
                throw new IllegalArgumentException(
                        "variable key must match " + VARIABLE_KEY_PATTERN.pattern() + ": '" + key + "'");
            }
            Object value = Objects.requireNonNull(entry.getValue(), "variable value for '" + key + "'");
            boolean supported = value instanceof String
                    || value instanceof Boolean
                    || value instanceof Integer
                    || value instanceof Long
                    || value instanceof Double
                    || value instanceof Float;
            if (!supported) {
                throw new IllegalArgumentException(
                        "Unsupported variable type for '" + key + "': " + value.getClass().getName());
            }
            if (value instanceof Double number && !Double.isFinite(number)) {
                throw new IllegalArgumentException("Variable '" + key + "' must be finite");
            }
            if (value instanceof Float number && !Float.isFinite(number)) {
                throw new IllegalArgumentException("Variable '" + key + "' must be finite");
            }
            copy.put(key, value);
        }
        return Collections.unmodifiableMap(copy);
    }
}
