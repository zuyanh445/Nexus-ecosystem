package io.github.zuyanh445.nexus.api.skills;

/**
 * Validated condition evaluated on the Paper server thread.
 *
 * <p>All conditions in a skill must return true for its actions to run.
 * Throwing an exception fails the execution.</p>
 */
@FunctionalInterface
public interface SkillCondition {

    boolean test(SkillContext context) throws Exception;
}
