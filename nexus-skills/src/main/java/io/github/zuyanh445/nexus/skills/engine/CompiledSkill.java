package io.github.zuyanh445.nexus.skills.engine;

import io.github.zuyanh445.nexus.api.skills.SkillAction;
import io.github.zuyanh445.nexus.api.skills.SkillCondition;
import io.github.zuyanh445.nexus.api.skills.SkillDefinition;
import io.github.zuyanh445.nexus.api.skills.TargetSelector;
import java.util.List;
import java.util.Objects;

/** Immutable compiled skill plan held by the engine. */
public record CompiledSkill(
        SkillDefinition definition,
        TargetSelector selector,
        List<SkillCondition> conditions,
        List<SkillAction> actions) {

    public CompiledSkill {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(selector, "selector");
        conditions = List.copyOf(Objects.requireNonNull(conditions, "conditions"));
        actions = List.copyOf(Objects.requireNonNull(actions, "actions"));
    }

    public String id() {
        return definition.id();
    }
}
