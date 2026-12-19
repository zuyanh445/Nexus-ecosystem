package io.github.zuyanh445.nexus.skills.engine;

import io.github.zuyanh445.nexus.api.skills.ActionRegistry;
import io.github.zuyanh445.nexus.api.skills.ConditionRegistry;
import io.github.zuyanh445.nexus.api.skills.SkillAction;
import io.github.zuyanh445.nexus.api.skills.SkillCondition;
import io.github.zuyanh445.nexus.api.skills.SkillContext;
import io.github.zuyanh445.nexus.api.skills.SkillDefinition;
import io.github.zuyanh445.nexus.api.skills.SkillEnvironment;
import io.github.zuyanh445.nexus.api.skills.SkillExecutionResult;
import io.github.zuyanh445.nexus.api.skills.SkillExecutionResult.Status;
import io.github.zuyanh445.nexus.api.skills.SkillLimits;
import io.github.zuyanh445.nexus.api.skills.SkillLoadResult;
import io.github.zuyanh445.nexus.api.skills.SkillLocation;
import io.github.zuyanh445.nexus.api.skills.SkillInvocation;
import io.github.zuyanh445.nexus.api.skills.SkillTarget;
import io.github.zuyanh445.nexus.api.skills.SkillsApi;
import io.github.zuyanh445.nexus.api.skills.TargetSelectorRegistry;
import io.github.zuyanh445.nexus.api.skills.TriggerRegistry;
import io.github.zuyanh445.nexus.skills.config.BuiltinTypes;
import io.github.zuyanh445.nexus.skills.config.SkillLoadOutcome;
import io.github.zuyanh445.nexus.skills.config.SkillLoader;
import io.github.zuyanh445.nexus.skills.io.BoundedTaskExecutor;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.random.RandomGenerator;

/**
 * Bounded, thread-safe implementation of the public {@link SkillsApi}.
 *
 * <p>Definitions are parsed and loaded on a background worker. All world,
 * entity and player work runs on the Paper server thread through
 * {@link SkillScheduler}; delayed actions are scheduled there and never block
 * the server thread. Each invocation has a shared action budget, chain depth
 * path and recursion check, and delayed continuations are tracked and bounded.
 * Closing the engine rejects new work, cancels active and delayed executions
 * and closes its loader executor.</p>
 */
public final class SkillEngine implements SkillsApi, AutoCloseable {

    private final SkillLimits limits;
    private final SkillScheduler scheduler;
    private final SkillEnvironment environment;
    private final RandomGenerator random;
    private final SimpleTriggerRegistry triggers = new SimpleTriggerRegistry();
    private final SimpleConditionRegistry conditions = new SimpleConditionRegistry();
    private final SimpleTargetSelectorRegistry targets = new SimpleTargetSelectorRegistry();
    private final SimpleActionRegistry actions = new SimpleActionRegistry();
    private final SkillLoader loader;
    private final BoundedTaskExecutor ioExecutor = new BoundedTaskExecutor("NexusSkills-Loader");
    private final ConcurrentHashMap<String, ExecutionState> activeExecutions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> cooldowns = new ConcurrentHashMap<>();
    private final AtomicInteger pendingDelayedTasks = new AtomicInteger();
    private final Object publishLock = new Object();
    private final Object lifecycleLock = new Object();

    private volatile SkillCatalog catalog = SkillCatalog.empty();
    private volatile Path skillsDirectory;
    private volatile boolean started;
    private volatile boolean closed;

    public SkillEngine(
            SkillLimits limits,
            SkillScheduler scheduler,
            SkillEnvironment environment,
            RandomGenerator random) {
        this.limits = Objects.requireNonNull(limits, "limits");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.environment = Objects.requireNonNull(environment, "environment");
        this.random = Objects.requireNonNull(random, "random");
        BuiltinTypes.registerAll(triggers, conditions, targets, actions);
        this.loader = new SkillLoader(limits, triggers, conditions, targets, actions);
    }

    @Override
    public SkillLimits limits() {
        return limits;
    }

    @Override
    public TriggerRegistry triggers() {
        return triggers;
    }

    @Override
    public ConditionRegistry conditions() {
        return conditions;
    }

    @Override
    public TargetSelectorRegistry targets() {
        return targets;
    }

    @Override
    public ActionRegistry actions() {
        return actions;
    }

    @Override
    public List<SkillDefinition> skills() {
        return catalog.definitions();
    }

    @Override
    public Optional<SkillDefinition> skill(String id) {
        if (id == null) {
            return Optional.empty();
        }
        CompiledSkill skill = catalog.find(id);
        return skill == null ? Optional.empty() : Optional.of(skill.definition());
    }

    /**
     * Starts the engine and starts the initial asynchronous load.
     *
     * @return future with the initial load result
     */
    public CompletableFuture<SkillLoadResult> start(Path skillsDir) {
        Objects.requireNonNull(skillsDir, "skillsDir");
        synchronized (lifecycleLock) {
            if (closed) {
                throw new IllegalStateException("SkillEngine is closed");
            }
            if (started) {
                throw new IllegalStateException("SkillEngine is already started");
            }
            skillsDirectory = skillsDir.toAbsolutePath().normalize();
            started = true;
        }
        return loadDefinitions();
    }

    @Override
    public CompletableFuture<SkillLoadResult> reload() {
        if (closed) {
            return CompletableFuture.failedFuture(new IllegalStateException("NexusSkills is disabled"));
        }
        if (!started) {
            return CompletableFuture.failedFuture(new IllegalStateException("NexusSkills has not started"));
        }
        return loadDefinitions();
    }

    private CompletableFuture<SkillLoadResult> loadDefinitions() {
        Path directory = skillsDirectory;
        if (directory == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("NexusSkills has not started"));
        }
        return ioExecutor.submit("load skill definitions", () -> loadAndPublish(directory));
    }

    private SkillLoadResult loadAndPublish(Path directory) {
        if (closed) {
            throw new IllegalStateException("NexusSkills is disabled");
        }
        SkillLoadOutcome outcome = loader.loadDirectory(directory);
        synchronized (publishLock) {
            if (closed) {
                throw new IllegalStateException("NexusSkills is disabled");
            }
            if (!outcome.success()) {
                return new SkillLoadResult(false, catalog.size(),
                        outcome.errors().isEmpty() ? List.of("Unknown load failure") : outcome.errors());
            }
            SkillCatalog loaded = Objects.requireNonNull(outcome.catalog(), "catalog");
            catalog = loaded;
            cooldowns.keySet().removeIf(key -> {
                int separator = key.indexOf('|');
                String skillId = separator < 0 ? key : key.substring(0, separator);
                return !loaded.contains(skillId);
            });
            return new SkillLoadResult(true, loaded.size(), List.of());
        }
    }

    @Override
    public CompletableFuture<SkillExecutionResult> invoke(SkillInvocation invocation) {
        Objects.requireNonNull(invocation, "invocation");
        if (closed || !started) {
            return CompletableFuture.failedFuture(new IllegalStateException("NexusSkills is not running"));
        }
        String executionId = invocation.executionId() != null
                ? invocation.executionId()
                : UUID.randomUUID().toString();
        CompletableFuture<SkillExecutionResult> future = new CompletableFuture<>();
        ExecutionState state = new ExecutionState(
                executionId, invocation, future, limits.maxActionsPerExecution());
        if (activeExecutions.putIfAbsent(executionId, state) != null) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("Execution ID is already active: " + executionId));
        }

        Runnable launch = () -> {
            if (state.finished.get()) {
                return;
            }
            if (closed) {
                finish(state, Status.CANCELLED, "NexusSkills is disabled");
                return;
            }
            executeTopLevel(state);
        };

        if (scheduler.isMainThread()) {
            launch.run();
        } else {
            try {
                scheduler.runOnMain(launch);
            } catch (RuntimeException error) {
                if (activeExecutions.remove(executionId, state)) {
                    if (state.finished.compareAndSet(false, true)) {
                        future.completeExceptionally(
                                new IllegalStateException("Failed to schedule skill execution", error));
                    }
                }
            }
        }

        if (closed && activeExecutions.remove(executionId, state)) {
            if (state.finished.compareAndSet(false, true)) {
                future.complete(new SkillExecutionResult(
                        executionId, invocation.skillId(), Status.CANCELLED,
                        state.actionsExecuted, state.targetsSelected, state.chainDepth,
                        "NexusSkills is disabled"));
            }
        }
        return future;
    }

    @Override
    public boolean cancelExecution(String executionId) {
        Objects.requireNonNull(executionId, "executionId");
        ExecutionState state = activeExecutions.get(executionId);
        if (state == null || state.finished.get()) {
            return false;
        }
        if (scheduler.isMainThread()) {
            return cancelState(state, "Cancelled by request");
        }
        try {
            scheduler.runOnMain(() -> cancelState(state, "Cancelled by request"));
            return true;
        } catch (RuntimeException error) {
            return false;
        }
    }

    private void executeTopLevel(ExecutionState state) {
        SkillInvocation invocation = state.invocation;
        SkillCatalog snapshot = catalog;
        state.catalog = snapshot;
        CompiledSkill skill = snapshot.find(invocation.skillId());
        if (skill == null) {
            finish(state, Status.FAILED, "Unknown skill '" + invocation.skillId() + "'");
            return;
        }
        if (!triggers.isRegistered(invocation.trigger())) {
            finish(state, Status.FAILED, "Unknown trigger '" + invocation.trigger() + "'");
            return;
        }
        if (!skill.definition().trigger().equals(invocation.trigger())) {
            finish(state, Status.FAILED, "Skill '" + skill.id() + "' uses trigger "
                    + skill.definition().trigger() + ", not " + invocation.trigger());
            return;
        }

        String cooldownKey = skill.id() + "|"
                + (invocation.casterId() == null ? "-" : invocation.casterId());
        long now = scheduler.currentTick();
        if (skill.definition().cooldownTicks() > 0) {
            Long until = cooldowns.get(cooldownKey);
            if (until != null) {
                if (now < until) {
                    finish(state, Status.SKIPPED,
                            "Skill is on cooldown for " + (until - now) + " more ticks");
                    return;
                }
                cooldowns.remove(cooldownKey, until);
            }
        }

        int maxTargets = limits.maxTargetsPerSelector();
        List<UUID> requestedTargets = invocation.targetIds();
        if (requestedTargets.size() > maxTargets) {
            finish(state, Status.FAILED, "Explicit target limit exceeded (maximum "
                    + maxTargets + " targets per invocation, got " + requestedTargets.size() + ")");
            return;
        }

        SkillTarget caster = null;
        if (invocation.casterId() != null) {
            try {
                caster = environment.findTarget(invocation.casterId()).orElse(null);
            } catch (RuntimeException error) {
                finish(state, Status.FAILED, "Failed to resolve caster: " + message(error));
                return;
            }
        }

        List<SkillTarget> explicitTargets = new ArrayList<>();
        Set<UUID> seenTargets = new HashSet<>();
        for (UUID targetId : requestedTargets) {
            try {
                SkillTarget target = environment.findTarget(targetId).orElse(null);
                if (target != null && target.isValid() && seenTargets.add(targetId)) {
                    explicitTargets.add(target);
                }
            } catch (RuntimeException error) {
                finish(state, Status.FAILED, "Failed to resolve target '" + targetId + "': " + message(error));
                return;
            }
        }

        SkillLocation location = invocation.location();
        if (location == null) {
            if (caster == null) {
                finish(state, Status.FAILED, "No execution location: provide a location or a valid caster");
                return;
            }
            try {
                location = caster.location();
            } catch (RuntimeException error) {
                finish(state, Status.FAILED, "Failed to read caster location: " + message(error));
                return;
            }
        }

        DefaultSkillContext context = new DefaultSkillContext(
                state.executionId,
                skill.id(),
                invocation.trigger(),
                0,
                Optional.ofNullable(caster),
                explicitTargets,
                location,
                invocation.variables(),
                environment,
                random);

        if (!prepareSkill(state, skill, context, 0)) {
            if (!state.finished.get()) {
                finish(state, Status.SKIPPED, "Conditions not met");
            }
            return;
        }
        if (skill.definition().cooldownTicks() > 0) {
            cooldowns.put(cooldownKey, scheduler.currentTick() + skill.definition().cooldownTicks());
        }
        runActions(state, context, skill, 0, List.of(skill.id()), () -> finish(state, Status.SUCCESS, null));
    }

    /**
     * Selects targets and evaluates conditions for one skill in the pipeline.
     *
     * @return true when the skill should run its actions; false when skipped or
     *     when the execution already finished with a failure
     */
    private boolean prepareSkill(
            ExecutionState state, CompiledSkill skill, DefaultSkillContext context, int depth) {
        List<SkillTarget> selected;
        try {
            selected = skill.selector().select(context);
        } catch (Exception error) {
            finish(state, Status.FAILED,
                    "Target selector '" + skill.definition().targetSelector() + "' failed: " + message(error));
            return false;
        }
        if (selected == null) {
            finish(state, Status.FAILED, "Target selector '" + skill.definition().targetSelector() + "' returned null");
            return false;
        }
        List<SkillTarget> capped = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (SkillTarget target : selected) {
            if (target == null || !target.isValid()) {
                continue;
            }
            if (capped.size() >= limits.maxTargetsPerSelector()) {
                break;
            }
            if (seen.add(target.id())) {
                capped.add(target);
            }
        }
        context.setTargets(capped);
        if (depth == 0) {
            state.targetsSelected = capped.size();
        }
        for (SkillCondition condition : skill.conditions()) {
            boolean passed;
            try {
                passed = condition.test(context);
            } catch (Exception error) {
                finish(state, Status.FAILED, "Condition failed: " + message(error));
                return false;
            }
            if (!passed) {
                return false;
            }
        }
        return true;
    }

    private void runActions(
            ExecutionState state,
            DefaultSkillContext context,
            CompiledSkill skill,
            int startIndex,
            List<String> chainPath,
            Runnable onComplete) {
        List<SkillAction> actionList = skill.actions();
        for (int index = startIndex; index < actionList.size(); index++) {
            if (state.finished.get() || closed) {
                return;
            }
            if (state.remainingActions <= 0) {
                finish(state, Status.FAILED, "Action limit exceeded (maximum "
                        + limits.maxActionsPerExecution() + " actions per execution)");
                return;
            }
            state.remainingActions--;
            SkillAction action = actionList.get(index);
            if (action instanceof DelayAction delay) {
                state.actionsExecuted++;
                scheduleDelay(state, context, skill, index + 1, chainPath, onComplete, delay.ticks());
                return;
            }
            if (action instanceof ChainAction chain) {
                state.actionsExecuted++;
                executeChain(state, context, skill, index + 1, chainPath, onComplete, chain);
                return;
            }
            try {
                action.execute(context);
                state.actionsExecuted++;
            } catch (Exception error) {
                finish(state, Status.FAILED, "Action failed: " + message(error));
                return;
            }
        }
        onComplete.run();
    }

    private void executeChain(
            ExecutionState state,
            DefaultSkillContext parentContext,
            CompiledSkill parentSkill,
            int parentNextIndex,
            List<String> parentPath,
            Runnable parentComplete,
            ChainAction chain) {
        CompiledSkill chained = state.catalog.find(chain.skillId());
        if (chained == null) {
            finish(state, Status.FAILED, "Chained skill not found: " + chain.skillId());
            return;
        }
        if (parentPath.contains(chain.skillId())) {
            finish(state, Status.FAILED, "Recursive skill chain detected: "
                    + String.join(" -> ", parentPath) + " -> " + chain.skillId());
            return;
        }
        int childDepth = parentPath.size();
        if (childDepth > limits.maxChainDepth()) {
            finish(state, Status.FAILED, "Chain depth limit exceeded (maximum "
                    + limits.maxChainDepth() + ")");
            return;
        }
        state.chainDepth = Math.max(state.chainDepth, childDepth);
        List<String> childPath = new ArrayList<>(parentPath);
        childPath.add(chain.skillId());
        List<String> immutableChildPath = List.copyOf(childPath);
        DefaultSkillContext childContext = parentContext.forChainedSkill(chained.id(), childDepth);
        Runnable resumeParent = () ->
                runActions(state, parentContext, parentSkill, parentNextIndex, parentPath, parentComplete);
        if (!prepareSkill(state, chained, childContext, childDepth)) {
            if (!state.finished.get() && !closed) {
                resumeParent.run();
            }
            return;
        }
        runActions(state, childContext, chained, 0, immutableChildPath, resumeParent);
    }

    private void scheduleDelay(
            ExecutionState state,
            DefaultSkillContext context,
            CompiledSkill skill,
            int nextIndex,
            List<String> chainPath,
            Runnable onComplete,
            long ticks) {
        if (closed) {
            finish(state, Status.CANCELLED, "NexusSkills is disabled");
            return;
        }
        if (pendingDelayedTasks.incrementAndGet() > limits.maxPendingDelayedTasks()) {
            pendingDelayedTasks.decrementAndGet();
            finish(state, Status.FAILED, "Pending delayed task limit exceeded (maximum "
                    + limits.maxPendingDelayedTasks() + ")");
            return;
        }
        state.delayPending = true;
        try {
            SkillScheduler.ScheduledHandle handle = scheduler.scheduleOnMain(() -> {
                if (!state.delayPending) {
                    return;
                }
                state.delayPending = false;
                state.pendingHandle = null;
                pendingDelayedTasks.decrementAndGet();
                if (state.finished.get() || closed) {
                    if (!state.finished.get()) {
                        finish(state, Status.CANCELLED, "NexusSkills is disabled");
                    }
                    return;
                }
                runActions(state, context, skill, nextIndex, chainPath, onComplete);
            }, ticks);
            if (state.delayPending) {
                state.pendingHandle = handle;
            } else {
                handle.cancel();
            }
        } catch (RuntimeException error) {
            if (state.delayPending) {
                state.delayPending = false;
                pendingDelayedTasks.decrementAndGet();
            }
            finish(state, Status.FAILED, "Failed to schedule delay: " + message(error));
        }
    }

    private boolean cancelState(ExecutionState state, String message) {
        if (!state.finished.compareAndSet(false, true)) {
            activeExecutions.remove(state.executionId, state);
            return false;
        }
        cancelPendingDelay(state);
        activeExecutions.remove(state.executionId, state);
        state.future.complete(new SkillExecutionResult(
                state.executionId, state.invocation.skillId(), Status.CANCELLED,
                state.actionsExecuted, state.targetsSelected, state.chainDepth, message));
        return true;
    }

    private void cancelPendingDelay(ExecutionState state) {
        if (!state.delayPending) {
            return;
        }
        state.delayPending = false;
        SkillScheduler.ScheduledHandle handle = state.pendingHandle;
        state.pendingHandle = null;
        if (handle != null) {
            try {
                handle.cancel();
            } catch (RuntimeException ignored) {
                // Cancellation during shutdown must continue releasing other work.
            }
        }
        pendingDelayedTasks.decrementAndGet();
    }

    private void finish(ExecutionState state, Status status, String message) {
        if (!state.finished.compareAndSet(false, true)) {
            return;
        }
        cancelPendingDelay(state);
        activeExecutions.remove(state.executionId, state);
        state.future.complete(new SkillExecutionResult(
                state.executionId, state.invocation.skillId(), status,
                state.actionsExecuted, state.targetsSelected, state.chainDepth, message));
    }

    /**
     * Disables the engine and cancels active and delayed work.
     *
     * <p>Call from the Paper server thread during plugin disable. Idempotent.</p>
     */
    @Override
    public void close() {
        synchronized (lifecycleLock) {
            if (closed) {
                return;
            }
            closed = true;
        }
        for (ExecutionState state : new ArrayList<>(activeExecutions.values())) {
            cancelState(state, "NexusSkills is disabled");
        }
        ioExecutor.close(Duration.ofSeconds(1));
        synchronized (publishLock) {
            catalog = SkillCatalog.empty();
        }
        cooldowns.clear();
        triggers.close();
        conditions.close();
        targets.close();
        actions.close();
    }

    private static String message(Throwable error) {
        Throwable cause = error;
        while ((cause instanceof java.util.concurrent.CompletionException
                || cause instanceof java.util.concurrent.ExecutionException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        String text = cause.getMessage();
        if (text == null || text.isBlank()) {
            return cause.getClass().getSimpleName();
        }
        return text;
    }
}
