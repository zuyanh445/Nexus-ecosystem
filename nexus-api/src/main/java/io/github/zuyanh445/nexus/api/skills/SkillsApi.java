package io.github.zuyanh445.nexus.api.skills;

import io.github.zuyanh445.nexus.api.ServiceKey;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Public service contract of NexusSkills.
 *
 * <p>NexusSkills registers one implementation in the NexusCore service registry
 * under {@link #SERVICE_KEY} during plugin enable and removes it during
 * disable. Consumers must not use a reference after NexusSkills disables.</p>
 *
 * <p>All methods are thread-safe. {@link #invoke(SkillInvocation)} may be
 * called from any thread; world, entity and player operations always run on
 * the Paper server thread. File loading runs on a background worker.</p>
 */
public interface SkillsApi {

    /** Core service key for the NexusSkills service. */
    ServiceKey<SkillsApi> SERVICE_KEY = ServiceKey.of("nexus", "skills", SkillsApi.class);

    /** Immutable execution limits used by this engine. */
    SkillLimits limits();

    /** Registry of supported skill trigger names. */
    TriggerRegistry triggers();

    /** Registry of supported condition types. */
    ConditionRegistry conditions();

    /** Registry of supported target selector types. */
    TargetSelectorRegistry targets();

    /** Registry of supported action types. */
    ActionRegistry actions();

    /** Immutable list of the currently active skill definitions. */
    List<SkillDefinition> skills();

    /** Finds an active skill definition by ID. */
    Optional<SkillDefinition> skill(String id);

    /**
     * Reloads skill definitions from the module skills directory on a
     * background worker. If any file is invalid the last-known-good catalog
     * stays active and the result contains the validation errors.
     *
     * @return future with the load result; fails with
     *     {@link IllegalStateException} when the engine is not running or closed
     */
    CompletableFuture<SkillLoadResult> reload();

    /**
     * Invokes a skill through the public API.
     *
     * <p>The returned future completes with {@link SkillExecutionResult.Status#SUCCESS},
     * {@link SkillExecutionResult.Status#SKIPPED} (conditions not met or
     * cooldown active), {@link SkillExecutionResult.Status#FAILED} (invalid
     * skill or trigger, runtime error or limit exceeded — including when
     * {@code invocation.targetIds().size()} exceeds
     * {@link SkillLimits#maxTargetsPerSelector()}, which is rejected before any
     * entity lookup) or {@link SkillExecutionResult.Status#CANCELLED}. It
     * completes exceptionally with {@link IllegalStateException} only when the
     * engine is closed, the execution ID is already active, or the server
     * scheduler rejects the task.</p>
     *
     * <p>Callers must not block the Paper server thread waiting for the
     * returned future (for example with {@code .get()} or {@code .join()}),
     * because delayed executions require the Paper scheduler to keep running.
     * Callbacks may execute on whichever thread completes the future; schedule
     * any Paper/Bukkit follow-up work on the server thread appropriately.</p>
     *
     * @throws NullPointerException if {@code invocation} is null
     */
    CompletableFuture<SkillExecutionResult> invoke(SkillInvocation invocation);

    /**
     * Requests cancellation of an active execution, including pending delayed
     * actions.
     *
     * @return true if the execution was active when the request was accepted
     */
    boolean cancelExecution(String executionId);
}
