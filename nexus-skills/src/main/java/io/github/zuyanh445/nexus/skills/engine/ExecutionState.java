package io.github.zuyanh445.nexus.skills.engine;

import io.github.zuyanh445.nexus.api.skills.SkillExecutionResult;
import io.github.zuyanh445.nexus.api.skills.SkillInvocation;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/** Mutable state for one top-level skill invocation; touched on the server thread. */
final class ExecutionState {

    final String executionId;
    final SkillInvocation invocation;
    final CompletableFuture<SkillExecutionResult> future;
    final AtomicBoolean finished = new AtomicBoolean();

    int remainingActions;
    int actionsExecuted;
    int targetsSelected;
    int chainDepth;
    SkillCatalog catalog = SkillCatalog.empty();
    boolean delayPending;
    SkillScheduler.ScheduledHandle pendingHandle;

    ExecutionState(
            String executionId,
            SkillInvocation invocation,
            CompletableFuture<SkillExecutionResult> future,
            int remainingActions) {
        this.executionId = executionId;
        this.invocation = invocation;
        this.future = future;
        this.remainingActions = remainingActions;
    }
}
