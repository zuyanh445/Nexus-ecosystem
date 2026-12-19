package io.github.zuyanh445.nexus.api.skills;

import java.util.Map;

/**
 * Parses and validates the {@code target-options} mapping for one selector.
 *
 * <p>The parser runs on a background worker thread and must not call Paper
 * APIs. Throw {@link SkillConfigException} with the relative field path when
 * the configuration is invalid.</p>
 */
@FunctionalInterface
public interface TargetSelectorFactory {

    TargetSelector parse(Map<String, Object> config, SkillLimits limits) throws SkillConfigException;
}
