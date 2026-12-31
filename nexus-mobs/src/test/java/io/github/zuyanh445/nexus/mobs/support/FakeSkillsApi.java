package io.github.zuyanh445.nexus.mobs.support;

import io.github.zuyanh445.nexus.api.skills.ActionRegistry;
import io.github.zuyanh445.nexus.api.skills.ConditionRegistry;
import io.github.zuyanh445.nexus.api.skills.SkillDefinition;
import io.github.zuyanh445.nexus.api.skills.SkillExecutionResult;
import io.github.zuyanh445.nexus.api.skills.SkillInvocation;
import io.github.zuyanh445.nexus.api.skills.SkillLimits;
import io.github.zuyanh445.nexus.api.skills.SkillLoadResult;
import io.github.zuyanh445.nexus.api.skills.SkillsApi;
import io.github.zuyanh445.nexus.api.skills.TargetSelectorRegistry;
import io.github.zuyanh445.nexus.api.skills.TriggerRegistry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Minimal fake SkillsApi recording trigger registrations and invocations. */
public final class FakeSkillsApi implements SkillsApi {

    private final FakeTriggerRegistry triggers = new FakeTriggerRegistry();
    private final List<SkillDefinition> definitions =
            Collections.synchronizedList(new ArrayList<>());
    private final List<SkillInvocation> invocations =
            Collections.synchronizedList(new ArrayList<>());
    public volatile boolean failInvoke;
    public volatile boolean failTriggerRegistration;

    /** Adds one loaded skill definition with a matching trigger. */
    public void addSkill(String id, String trigger) {
        definitions.add(new SkillDefinition(id, trigger, 0, "SELF", 0, 1, "test.yml"));
    }

    public List<SkillInvocation> invocations() {
        synchronized (invocations) {
            return List.copyOf(invocations);
        }
    }

    public Set<String> registeredTriggers() {
        return triggers.names();
    }

    @Override
    public SkillLimits limits() {
        return SkillLimits.defaults();
    }

    @Override
    public TriggerRegistry triggers() {
        return triggers;
    }

    @Override
    public ConditionRegistry conditions() {
        return null;
    }

    @Override
    public TargetSelectorRegistry targets() {
        return null;
    }

    @Override
    public ActionRegistry actions() {
        return null;
    }

    @Override
    public List<SkillDefinition> skills() {
        synchronized (definitions) {
            return List.copyOf(definitions);
        }
    }

    @Override
    public Optional<SkillDefinition> skill(String id) {
        synchronized (definitions) {
            return definitions.stream().filter(skill -> skill.id().equals(id)).findFirst();
        }
    }

    @Override
    public CompletableFuture<SkillLoadResult> reload() {
        return CompletableFuture.completedFuture(
                new SkillLoadResult(true, skills().size(), List.of()));
    }

    @Override
    public CompletableFuture<SkillExecutionResult> invoke(SkillInvocation invocation) {
        invocations.add(invocation);
        if (failInvoke) {
            return CompletableFuture.failedFuture(new IllegalStateException("invoke failed"));
        }
        return CompletableFuture.completedFuture(new SkillExecutionResult(
                UUID.randomUUID().toString(),
                invocation.skillId(),
                SkillExecutionResult.Status.SUCCESS,
                1,
                0,
                0,
                null));
    }

    @Override
    public boolean cancelExecution(String executionId) {
        return false;
    }

    private final class FakeTriggerRegistry implements TriggerRegistry {
        private final Set<String> names = Collections.synchronizedSet(new LinkedHashSet<>());

        @Override
        public void register(String name) {
            if (failTriggerRegistration) {
                throw new IllegalStateException("trigger registration failed");
            }
            if (name == null || !name.matches("[A-Z][A-Z0-9_]{0,63}")) {
                throw new IllegalArgumentException("invalid trigger name: " + name);
            }
            names.add(name);
        }

        @Override
        public boolean isRegistered(String name) {
            return names.contains(name);
        }

        @Override
        public Set<String> names() {
            synchronized (names) {
                return Set.copyOf(names);
            }
        }
    }
}
