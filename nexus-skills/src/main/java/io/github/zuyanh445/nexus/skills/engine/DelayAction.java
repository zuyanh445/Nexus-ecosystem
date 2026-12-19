package io.github.zuyanh445.nexus.skills.engine;

import io.github.zuyanh445.nexus.api.skills.SkillAction;
import io.github.zuyanh445.nexus.api.skills.SkillContext;

/**
 * Internal control action that suspends the remaining action sequence for a
 * number of ticks. The engine intercepts this type before calling
 * {@link #execute(SkillContext)}.
 */
public record DelayAction(long ticks) implements SkillAction {

    public DelayAction {
        if (ticks < 1) {
            throw new IllegalArgumentException("ticks must be at least 1");
        }
    }

    @Override
    public void execute(SkillContext context) {
        throw new IllegalStateException("DELAY must be handled by the skill engine");
    }
}
