package io.github.zuyanh445.nexus.skills.config;

import io.github.zuyanh445.nexus.skills.engine.SimpleActionRegistry;
import io.github.zuyanh445.nexus.skills.engine.SimpleConditionRegistry;
import io.github.zuyanh445.nexus.skills.engine.SimpleTargetSelectorRegistry;
import io.github.zuyanh445.nexus.skills.engine.SimpleTriggerRegistry;

/** Registers all built-in trigger, condition, selector and action types. */
public final class BuiltinTypes {

    public static final String MANUAL_TRIGGER = "MANUAL";

    private BuiltinTypes() {
    }

    public static void registerAll(
            SimpleTriggerRegistry triggers,
            SimpleConditionRegistry conditions,
            SimpleTargetSelectorRegistry targets,
            SimpleActionRegistry actions) {
        triggers.register(MANUAL_TRIGGER);
        BuiltinConditions.register(conditions);
        BuiltinTargetSelectors.register(targets);
        BuiltinActions.register(actions);
    }
}
