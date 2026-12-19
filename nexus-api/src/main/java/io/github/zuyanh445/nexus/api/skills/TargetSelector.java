package io.github.zuyanh445.nexus.api.skills;

import java.util.List;

/**
 * Validated target selector evaluated on the Paper server thread.
 *
 * <p>Returned targets are capped by the engine to
 * {@link SkillLimits#maxTargetsPerSelector()}. Throwing an exception fails the
 * execution.</p>
 */
@FunctionalInterface
public interface TargetSelector {

    List<SkillTarget> select(SkillContext context) throws Exception;
}
