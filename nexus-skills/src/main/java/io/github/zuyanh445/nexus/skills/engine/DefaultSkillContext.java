package io.github.zuyanh445.nexus.skills.engine;

import io.github.zuyanh445.nexus.api.skills.SkillContext;
import io.github.zuyanh445.nexus.api.skills.SkillEnvironment;
import io.github.zuyanh445.nexus.api.skills.SkillLocation;
import io.github.zuyanh445.nexus.api.skills.SkillTarget;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.random.RandomGenerator;

/** Internal immutable-except-targets execution context. Targets are set once before conditions run. */
final class DefaultSkillContext implements SkillContext {

    private final String executionId;
    private final String skillId;
    private final String trigger;
    private final int chainDepth;
    private final Optional<SkillTarget> caster;
    private final SkillLocation location;
    private final Map<String, Object> variables;
    private final SkillEnvironment environment;
    private final RandomGenerator random;
    private List<SkillTarget> targets;

    DefaultSkillContext(
            String executionId,
            String skillId,
            String trigger,
            int chainDepth,
            Optional<SkillTarget> caster,
            List<SkillTarget> initialTargets,
            SkillLocation location,
            Map<String, Object> variables,
            SkillEnvironment environment,
            RandomGenerator random) {
        this.executionId = Objects.requireNonNull(executionId, "executionId");
        this.skillId = Objects.requireNonNull(skillId, "skillId");
        this.trigger = Objects.requireNonNull(trigger, "trigger");
        this.chainDepth = chainDepth;
        this.caster = Objects.requireNonNull(caster, "caster");
        this.targets = List.copyOf(Objects.requireNonNull(initialTargets, "initialTargets"));
        this.location = Objects.requireNonNull(location, "location");
        this.variables = Map.copyOf(Objects.requireNonNull(variables, "variables"));
        this.environment = Objects.requireNonNull(environment, "environment");
        this.random = Objects.requireNonNull(random, "random");
    }

    @Override
    public String executionId() {
        return executionId;
    }

    @Override
    public String skillId() {
        return skillId;
    }

    @Override
    public String trigger() {
        return trigger;
    }

    @Override
    public int chainDepth() {
        return chainDepth;
    }

    @Override
    public Optional<SkillTarget> caster() {
        return caster;
    }

    @Override
    public List<SkillTarget> targets() {
        return targets;
    }

    @Override
    public SkillLocation location() {
        return location;
    }

    @Override
    public Map<String, Object> variables() {
        return variables;
    }

    @Override
    public SkillEnvironment environment() {
        return environment;
    }

    @Override
    public RandomGenerator random() {
        return random;
    }

    void setTargets(List<SkillTarget> selected) {
        this.targets = List.copyOf(Objects.requireNonNull(selected, "selected"));
    }

    DefaultSkillContext forChainedSkill(String newSkillId, int newDepth) {
        return new DefaultSkillContext(
                executionId, newSkillId, trigger, newDepth, caster,
                targets, location, variables, environment, random);
    }
}
