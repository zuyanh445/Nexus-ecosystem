package io.github.zuyanh445.nexus.api.skills;

import java.util.Map;

/**
 * Parses and validates one condition entry from a skill definition.
 *
 * <p>The parser runs on a background worker thread and must not call Paper
 * APIs. The supplied map contains the YAML fields without the {@code type}
 * key. Throw {@link SkillConfigException} with the relative field path when
 * the configuration is invalid.</p>
 */
@FunctionalInterface
public interface ConditionFactory {

    SkillCondition parse(Map<String, Object> config, SkillLimits limits) throws SkillConfigException;
}
