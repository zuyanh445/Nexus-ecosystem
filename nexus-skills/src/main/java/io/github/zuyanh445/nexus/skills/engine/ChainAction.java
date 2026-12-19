package io.github.zuyanh445.nexus.skills.engine;

import io.github.zuyanh445.nexus.api.skills.SkillAction;
import io.github.zuyanh445.nexus.api.skills.SkillContext;

/**
 * Internal control action that runs another loaded skill. The engine
 * intercepts this type before calling {@link #execute(SkillContext)}.
 */
public record ChainAction(String skillId) implements SkillAction {

    public ChainAction {
        if (skillId == null || skillId.isBlank()) {
            throw new IllegalArgumentException("skillId must not be blank");
        }
    }

    @Override
    public void execute(SkillContext context) {
        throw new IllegalStateException("CHAIN must be handled by the skill engine");
    }
}
