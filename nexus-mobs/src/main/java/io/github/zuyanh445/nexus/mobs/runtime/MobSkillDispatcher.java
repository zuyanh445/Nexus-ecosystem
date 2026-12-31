package io.github.zuyanh445.nexus.mobs.runtime;

import io.github.zuyanh445.nexus.api.NexusApi;
import io.github.zuyanh445.nexus.api.skills.SkillDefinition;
import io.github.zuyanh445.nexus.api.skills.SkillExecutionResult;
import io.github.zuyanh445.nexus.api.skills.SkillInvocation;
import io.github.zuyanh445.nexus.api.skills.SkillLocation;
import io.github.zuyanh445.nexus.api.skills.SkillsApi;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Optional NexusSkills integration through the public {@link SkillsApi}.
 *
 * <p>NexusMobs never depends on the NexusSkills implementation. When the
 * service is present it registers the bounded lifecycle trigger names and, on
 * spawn, death and boss phase transition, invokes loaded skills whose trigger
 * matches the lifecycle trigger. Invocations are asynchronous and bounded per
 * event. When the service is absent or the dispatcher is closed, all methods
 * are safe no-ops.</p>
 */
public final class MobSkillDispatcher {

    /** Maximum number of matching skills invoked for one lifecycle event. */
    public static final int MAX_SKILLS_PER_DISPATCH = 16;

    private final NexusApi api;
    private final Logger logger;
    private volatile boolean closed;

    public MobSkillDispatcher(NexusApi api, Logger logger) {
        this.api = Objects.requireNonNull(api, "api");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /** Best-effort registration of lifecycle trigger names when NexusSkills is present. */
    public void registerTriggers() {
        if (closed) {
            return;
        }
        SkillsApi skills = skills();
        if (skills == null) {
            return;
        }
        for (MobLifecycleTrigger trigger : MobLifecycleTrigger.values()) {
            ensureTriggerRegistered(skills, trigger.triggerName());
        }
    }

    /**
     * Dispatches one lifecycle trigger to matching loaded skills.
     *
     * @param trigger lifecycle trigger
     * @param record runtime record of the mob
     * @param casterId mob entity UUID
     * @param location immutable execution location snapshot
     * @param extraVariables additional string variables (for example phase names)
     */
    public void dispatch(
            MobLifecycleTrigger trigger,
            MobRuntimeRecord record,
            UUID casterId,
            SkillLocation location,
            Map<String, String> extraVariables) {
        if (closed) {
            return;
        }
        Objects.requireNonNull(trigger, "trigger");
        Objects.requireNonNull(record, "record");
        Objects.requireNonNull(extraVariables, "extraVariables");
        SkillsApi skills = skills();
        if (skills == null) {
            return;
        }
        for (MobLifecycleTrigger value : MobLifecycleTrigger.values()) {
            ensureTriggerRegistered(skills, value.triggerName());
        }
        List<SkillDefinition> definitions;
        try {
            definitions = new ArrayList<>(skills.skills());
        } catch (RuntimeException error) {
            return;
        }
        List<SkillDefinition> matching = new ArrayList<>();
        for (SkillDefinition definition : definitions) {
            if (definition.trigger().equals(trigger.triggerName())) {
                matching.add(definition);
            }
        }
        matching.sort(Comparator.comparing(SkillDefinition::id));
        int limit = Math.min(matching.size(), MAX_SKILLS_PER_DISPATCH);
        if (limit == 0) {
            return;
        }
        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("mob_id", record.identity().definitionId());
        variables.put("mob_instance_id", record.identity().instanceId().toString());
        for (Map.Entry<String, String> entry : extraVariables.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                variables.put(entry.getKey(), entry.getValue());
            }
        }
        for (int index = 0; index < limit; index++) {
            if (closed) {
                return;
            }
            SkillDefinition definition = matching.get(index);
            SkillInvocation invocation;
            try {
                invocation = new SkillInvocation(
                        null,
                        definition.id(),
                        trigger.triggerName(),
                        casterId,
                        List.of(),
                        location,
                        new LinkedHashMap<>(variables));
            } catch (RuntimeException error) {
                logFine("Skipped invalid mob lifecycle skill invocation for '" + definition.id() + "'", error);
                continue;
            }
            invoke(skills, definition.id(), invocation);
        }
    }

    private void invoke(SkillsApi skills, String skillId, SkillInvocation invocation) {
        CompletableFuture<SkillExecutionResult> future;
        try {
            future = skills.invoke(invocation);
        } catch (RuntimeException error) {
            logFine("Failed to invoke mob lifecycle skill '" + skillId + "'", error);
            return;
        }
        if (future == null) {
            return;
        }
        future.whenComplete((result, error) -> {
            if (closed) {
                return;
            }
            if (error != null) {
                logFine("Mob lifecycle skill '" + skillId + "' completed exceptionally", error);
            } else if (result != null && result.status() == SkillExecutionResult.Status.FAILED) {
                logFine("Mob lifecycle skill '" + skillId + "' failed: " + result.message(), null);
            }
        });
    }

    private void ensureTriggerRegistered(SkillsApi skills, String name) {
        try {
            if (!skills.triggers().isRegistered(name)) {
                skills.triggers().register(name);
            }
        } catch (RuntimeException error) {
            logFine("Could not register NexusSkills trigger '" + name + "'", error);
        }
    }

    private SkillsApi skills() {
        try {
            return api.services().find(SkillsApi.SERVICE_KEY).orElse(null);
        } catch (RuntimeException error) {
            return null;
        }
    }

    private void logFine(String message, Throwable error) {
        if (closed) {
            return;
        }
        if (error == null) {
            logger.fine(message);
        } else {
            logger.log(Level.FINE, message, error);
        }
    }

    /** Disables dispatch; later lifecycle events are ignored. Idempotent. */
    public void close() {
        closed = true;
    }
}
