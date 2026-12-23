package io.github.zuyanh445.nexus.combat.support;

import io.github.zuyanh445.nexus.api.combat.DamageCalculation;
import io.github.zuyanh445.nexus.api.combat.DamageRequest;
import io.github.zuyanh445.nexus.combat.application.ApplicationOutcome;
import io.github.zuyanh445.nexus.combat.application.CombatTargetAdapter;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** Deterministic Paper-free target adapter fake for engine tests. */
public final class FakeTargetAdapter implements CombatTargetAdapter {

    private final CopyOnWriteArrayList<Call> calls = new CopyOnWriteArrayList<>();
    private final AtomicInteger cancelCount = new AtomicInteger();
    private final AtomicInteger closeCount = new AtomicInteger();
    private volatile RuntimeException applyFailure;
    private volatile boolean returnNullHandle;
    private volatile ApplicationOutcome immediateOutcome;

    @Override
    public ApplyHandle apply(
            DamageRequest request,
            DamageCalculation calculation,
            Consumer<ApplicationOutcome> completion) {
        if (applyFailure != null) {
            throw applyFailure;
        }
        Call call = new Call(request, calculation, completion);
        calls.add(call);
        ApplicationOutcome immediate = immediateOutcome;
        if (immediate != null) {
            call.complete(immediate);
        }
        if (returnNullHandle) {
            return null;
        }
        return () -> {
            if (call.cancelled.compareAndSet(false, true)) {
                cancelCount.incrementAndGet();
            }
        };
    }

    @Override
    public void close() {
        closeCount.incrementAndGet();
    }

    public List<Call> calls() {
        return List.copyOf(calls);
    }

    public Call lastCall() {
        if (calls.isEmpty()) {
            throw new IllegalStateException("No adapter calls");
        }
        return calls.getLast();
    }

    public void completeLast(ApplicationOutcome outcome) {
        lastCall().complete(outcome);
    }

    public void complete(int index, ApplicationOutcome outcome) {
        calls.get(index).complete(outcome);
    }

    public int cancelCount() {
        return cancelCount.get();
    }

    public int closeCount() {
        return closeCount.get();
    }

    public void failApply(RuntimeException failure) {
        this.applyFailure = failure;
    }

    public void returnNullHandle(boolean value) {
        this.returnNullHandle = value;
    }

    public void completeImmediately(ApplicationOutcome outcome) {
        this.immediateOutcome = outcome;
    }

    /** One recorded application call. */
    public static final class Call {
        public final DamageRequest request;
        public final DamageCalculation calculation;
        public final Consumer<ApplicationOutcome> completion;
        private final java.util.concurrent.atomic.AtomicBoolean completed =
                new java.util.concurrent.atomic.AtomicBoolean();
        private final java.util.concurrent.atomic.AtomicBoolean cancelled =
                new java.util.concurrent.atomic.AtomicBoolean();

        private Call(
                DamageRequest request,
                DamageCalculation calculation,
                Consumer<ApplicationOutcome> completion) {
            this.request = Objects.requireNonNull(request, "request");
            this.calculation = Objects.requireNonNull(calculation, "calculation");
            this.completion = Objects.requireNonNull(completion, "completion");
        }

        public void complete(ApplicationOutcome outcome) {
            if (completed.compareAndSet(false, true)) {
                completion.accept(outcome);
            }
        }

        public boolean cancelled() {
            return cancelled.get();
        }
    }
}
