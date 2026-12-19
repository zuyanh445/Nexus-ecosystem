package io.github.zuyanh445.nexus.api.skills;

/**
 * Validated action executed on the Paper server thread.
 *
 * <p>Actions must return quickly and must not block or sleep. Throwing an
 * exception stops the execution and reports a failed result. DELAY and CHAIN
 * are control actions handled by the engine; user actions run normally.</p>
 */
@FunctionalInterface
public interface SkillAction {

    void execute(SkillContext context) throws Exception;
}
