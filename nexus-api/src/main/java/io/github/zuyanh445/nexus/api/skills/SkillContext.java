package io.github.zuyanh445.nexus.api.skills;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.random.RandomGenerator;

/**
 * Immutable execution view passed to selectors, conditions and actions.
 *
 * <p>All methods must be called on the Paper server thread during execution.
 * {@link #environment()} gives access to bounded Paper operations and
 * {@link #random()} gives a seeded or shared random source so CHANCE is
 * testable.</p>
 */
public interface SkillContext {

    /** Execution ID shared by chained and delayed actions. */
    String executionId();

    /** ID of the skill currently running. */
    String skillId();

    /** Trigger that started the top-level execution. */
    String trigger();

    /** Current CHAIN depth; zero for the top-level skill. */
    int chainDepth();

    /** Caster target when the caster UUID resolved to a valid entity. */
    Optional<SkillTarget> caster();

    /** Selected targets for the current skill. */
    List<SkillTarget> targets();

    /** Execution location snapshot. */
    SkillLocation location();

    /** Restricted immutable variables from the top-level invocation. */
    Map<String, Object> variables();

    /** Paper-facing operation adapter. */
    SkillEnvironment environment();

    /** Random source for bounded chance checks. */
    RandomGenerator random();
}
