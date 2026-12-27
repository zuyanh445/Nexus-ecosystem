package io.github.zuyanh445.nexus.combat.engine;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.Subscription;
import io.github.zuyanh445.nexus.api.combat.DamageAppliedEvent;
import io.github.zuyanh445.nexus.api.combat.DamageCalculationEvent;
import io.github.zuyanh445.nexus.api.combat.DamageMitigationMode;
import io.github.zuyanh445.nexus.api.combat.DamageRequest;
import io.github.zuyanh445.nexus.api.combat.DamageResult;
import io.github.zuyanh445.nexus.api.combat.DamageType;
import io.github.zuyanh445.nexus.combat.application.ApplicationOutcome;
import io.github.zuyanh445.nexus.combat.support.EngineFixture;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class DoubleApplicationRegressionTest {

    private static final UUID TARGET = UUID.fromString("00000000-0000-0000-0000-000000000801");

    private static DamageRequest request() {
        return DamageRequest.simple(TARGET, DamageType.PHYSICAL, 10.0);
    }

    private static CombatLimits limitsWithPending(int maxPending) {
        CombatLimits defaults = CombatLimits.defaults();
        return new CombatLimits(
                defaults.maxModifiers(),
                defaults.maxDamageTypes(),
                defaults.maxProfiles(),
                maxPending,
                defaults.maxProfileFiles(),
                defaults.maxProfileFileBytes(),
                defaults.maxProfileCodePoints(),
                defaults.maxProfileAliases(),
                defaults.maxQueuedProfileTasks());
    }

    @Test
    void oneApplySchedulesOneAdapterCallAndDuplicateCompletionsAreIgnored() throws Exception {
        try (EngineFixture fixture = new EngineFixture(limitsWithPending(1))) {
            AtomicInteger calcEvents = new AtomicInteger();
            AtomicInteger appliedEvents = new AtomicInteger();
            AtomicBoolean nestedCalculationSubmitted = new AtomicBoolean();
            Subscription calcSubscription = fixture.events.subscribe(
                    DamageCalculationEvent.class,
                    event -> {
                        calcEvents.incrementAndGet();
                        if (nestedCalculationSubmitted.compareAndSet(false, true)) {
                            // Observing a calculation event may calculate a new value, but it
                            // must not submit another damage application.
                            var nested = fixture.engine.calculate(event.request());
                            assertTrue(nested.valid(), nested::reason);
                        }
                    });
            Subscription appliedSubscription = fixture.events.subscribe(
                    DamageAppliedEvent.class, event -> appliedEvents.incrementAndGet());
            try {
                CompletableFuture<DamageResult> future = fixture.engine.apply(request());
                assertEquals(1, fixture.adapter.calls().size());
                assertEquals(2, calcEvents.get());
                assertEquals(0, appliedEvents.get());
                assertFalse(future.isDone());

                var call = fixture.adapter.lastCall();
                ApplicationOutcome first = ApplicationOutcome.applied(7.0, 5.0);
                call.completion.accept(first);
                // Duplicate and conflicting completion callbacks must be ignored.
                call.completion.accept(ApplicationOutcome.failed("late duplicate"));
                call.completion.accept(ApplicationOutcome.cancelled(0.0, "late duplicate"));
                call.completion.accept(ApplicationOutcome.applied(99.0, 99.0));

                DamageResult result = future.get(1, SECONDS);
                assertEquals(DamageResult.Status.APPLIED, result.status());
                assertEquals(7.0, result.eventAdjustedAmount());
                assertEquals(5.0, result.observedHealthDelta());
                assertEquals(1, fixture.adapter.calls().size());
                assertEquals(1, appliedEvents.get());
                assertEquals(1, fixture.events.published(DamageAppliedEvent.class).size(),
                        "only the first completion publishes one applied event");
                assertEquals(2, calcEvents.get());

                // The single pending slot is released exactly once and remains usable.
                CompletableFuture<DamageResult> next = fixture.engine.apply(request());
                assertEquals(2, fixture.adapter.calls().size());
                assertFalse(next.isDone());
                fixture.adapter.lastCall().completion.accept(ApplicationOutcome.applied(4.0, 4.0));
                assertEquals(DamageResult.Status.APPLIED, next.get(1, SECONDS).status());
            } finally {
                calcSubscription.close();
                appliedSubscription.close();
            }
        }
    }

    @Test
    void concurrentDuplicateCompletionCallbacksCompleteAndPublishExactlyOnce() throws Exception {
        try (EngineFixture fixture = new EngineFixture(limitsWithPending(1))) {
            CompletableFuture<DamageResult> future = fixture.engine.apply(request());
            var call = fixture.adapter.lastCall();
            int threads = 6;
            int attempts = 25;
            ExecutorService workers = Executors.newFixedThreadPool(threads);
            CountDownLatch ready = new CountDownLatch(threads);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> tasks = new ArrayList<>();
            try {
                for (int worker = 0; worker < threads; worker++) {
                    int workerIndex = worker;
                    tasks.add(workers.submit(() -> {
                        ready.countDown();
                        start.await();
                        for (int attempt = 0; attempt < attempts; attempt++) {
                            ApplicationOutcome outcome = switch ((workerIndex + attempt) % 3) {
                                case 0 -> ApplicationOutcome.applied(6.0, 4.0);
                                case 1 -> ApplicationOutcome.failed("competing failure");
                                default -> ApplicationOutcome.cancelled(0.0, "competing cancel");
                            };
                            call.completion.accept(outcome);
                        }
                        return null;
                    }));
                }
                assertTrue(ready.await(2, SECONDS));
                start.countDown();
                for (Future<?> task : tasks) {
                    task.get(5, SECONDS);
                }
            } finally {
                workers.shutdownNow();
            }

            DamageResult result = future.get(1, SECONDS);
            assertNotNull(result);
            assertEquals(1, fixture.events.published(DamageCalculationEvent.class).size());
            assertEquals(1, fixture.events.published(DamageAppliedEvent.class).size());
            assertEquals(result, fixture.events.published(DamageAppliedEvent.class).getFirst().result());
            assertEquals(1, fixture.adapter.calls().size());

            CompletableFuture<DamageResult> next = fixture.engine.apply(request());
            assertNotNull(next);
            assertFalse(next.isDone());
            assertEquals(2, fixture.adapter.calls().size());
            fixture.adapter.lastCall().completion.accept(ApplicationOutcome.applied(3.0, 3.0));
            assertEquals(DamageResult.Status.APPLIED, next.get(1, SECONDS).status());
        }
    }

    @Test
    void shutdownCancelsPendingOnceAndLateCompletionCannotReapplyOrCompleteTwice() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            CompletableFuture<DamageResult> first = fixture.engine.apply(request());
            CompletableFuture<DamageResult> second = fixture.engine.apply(request());
            assertEquals(2, fixture.adapter.calls().size());
            var firstCall = fixture.adapter.calls().get(0);
            var secondCall = fixture.adapter.calls().get(1);
            fixture.events.clear();

            fixture.engine.close();

            assertEquals(2, fixture.adapter.cancelCount());
            assertEquals(1, fixture.adapter.closeCount());
            assertTrue(firstCall.cancelled());
            assertTrue(secondCall.cancelled());
            for (CompletableFuture<DamageResult> future : List.of(first, second)) {
                DamageResult result = future.get(1, SECONDS);
                assertEquals(DamageResult.Status.FAILED, result.status());
                assertEquals("NexusCombat is disabled", result.reason());
                assertNull(result.eventAdjustedAmount());
                assertNull(result.observedHealthDelta());
            }
            assertEquals(2, fixture.events.published(DamageAppliedEvent.class).size());
            assertEquals(0, fixture.events.published(DamageCalculationEvent.class).size());

            // Late adapter callbacks after shutdown must not publish or change anything.
            firstCall.completion.accept(ApplicationOutcome.applied(10.0, 10.0));
            secondCall.completion.accept(ApplicationOutcome.failed("late"));
            assertEquals(2, fixture.events.published(DamageAppliedEvent.class).size());
            assertEquals(DamageResult.Status.FAILED, first.get(1, SECONDS).status());
            assertEquals("NexusCombat is disabled", second.get(1, SECONDS).reason());
            assertEquals(2, fixture.adapter.calls().size());
            assertEquals(2, fixture.adapter.cancelCount());

            fixture.engine.close();
            assertEquals(1, fixture.adapter.closeCount());
            assertEquals(2, fixture.adapter.cancelCount());

            CompletableFuture<DamageResult> afterClose = fixture.engine.apply(request());
            assertTrue(afterClose.isCompletedExceptionally());
            assertEquals(2, fixture.adapter.calls().size(), "closed engine must not dispatch damage");
        }
    }

    @Test
    void completionRacingShutdownCompletesEachRequestExactlyOnce() throws Exception {
        for (int iteration = 0; iteration < 12; iteration++) {
            EngineFixture fixture = new EngineFixture();
            try {
                CompletableFuture<DamageResult> future = fixture.engine.apply(request());
                var call = fixture.adapter.lastCall();
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                AtomicReference<Throwable> failure = new AtomicReference<>();
                Thread completer = new Thread(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        call.completion.accept(ApplicationOutcome.applied(6.0, 4.0));
                    } catch (Throwable error) {
                        failure.compareAndSet(null, error);
                    }
                }, "completion-racer");
                Thread closer = new Thread(() -> {
                    ready.countDown();
                    try {
                        start.await();
                        fixture.engine.close();
                    } catch (Throwable error) {
                        failure.compareAndSet(null, error);
                    }
                }, "close-racer");
                completer.start();
                closer.start();
                assertTrue(ready.await(2, SECONDS));
                start.countDown();
                completer.join(5_000);
                closer.join(5_000);
                assertFalse(completer.isAlive());
                assertFalse(closer.isAlive());
                if (failure.get() != null) {
                    throw new AssertionError("race worker failed", failure.get());
                }

                DamageResult result = future.get(1, SECONDS);
                assertTrue(result.status() == DamageResult.Status.APPLIED
                        || result.status() == DamageResult.Status.FAILED);
                assertEquals(1, fixture.events.published(DamageCalculationEvent.class).size());
                assertEquals(1, fixture.events.published(DamageAppliedEvent.class).size());
                assertEquals(result, fixture.events.published(DamageAppliedEvent.class)
                        .getFirst().result());
                assertEquals(1, fixture.adapter.calls().size());
                assertTrue(fixture.adapter.cancelCount() <= 1);
                fixture.engine.close();
                assertEquals(1, fixture.events.published(DamageAppliedEvent.class).size());
                assertEquals(1, fixture.adapter.closeCount());
                assertEquals(1, fixture.adapter.calls().size());
            } finally {
                fixture.close();
            }
        }
    }

    @Test
    void separateRequestsCompleteIndependentlyWithoutCrossAttribution() throws Exception {
        try (EngineFixture fixture = new EngineFixture(limitsWithPending(2))) {
            DamageRequest firstRequest = new DamageRequest(
                    UUID.fromString("00000000-0000-0000-0000-000000000811"), null, null, null,
                    TARGET, DamageType.PHYSICAL, 10.0, DamageRequest.DEFAULT_PROFILE_ID,
                    java.util.Map.of(), DamageMitigationMode.PAPER_VANILLA);
            DamageRequest secondRequest = new DamageRequest(
                    UUID.fromString("00000000-0000-0000-0000-000000000812"), null, null, null,
                    TARGET, DamageType.PHYSICAL, 20.0, DamageRequest.DEFAULT_PROFILE_ID,
                    java.util.Map.of(), DamageMitigationMode.PAPER_VANILLA);
            CompletableFuture<DamageResult> first = fixture.engine.apply(firstRequest);
            CompletableFuture<DamageResult> second = fixture.engine.apply(secondRequest);
            assertEquals(2, fixture.adapter.calls().size());
            assertTrue(firstRequest.requestId() != secondRequest.requestId());

            // Complete in reverse order; each future and event gets its own request/calculation.
            fixture.adapter.calls().get(1).completion.accept(ApplicationOutcome.applied(15.0, 15.0));
            fixture.adapter.calls().get(0).completion.accept(ApplicationOutcome.applied(8.0, 8.0));
            DamageResult firstResult = first.get(1, SECONDS);
            DamageResult secondResult = second.get(1, SECONDS);
            assertEquals(DamageResult.Status.APPLIED, firstResult.status());
            assertEquals(firstRequest, firstResult.request());
            assertEquals(10.0, firstResult.calculation().finalAmount(), 1.0e-9);
            assertEquals(8.0, firstResult.eventAdjustedAmount());
            assertEquals(DamageResult.Status.APPLIED, secondResult.status());
            assertEquals(secondRequest, secondResult.request());
            assertEquals(20.0, secondResult.calculation().finalAmount(), 1.0e-9);
            assertEquals(15.0, secondResult.eventAdjustedAmount());
            List<DamageAppliedEvent> applied = fixture.events.published(DamageAppliedEvent.class);
            assertEquals(2, applied.size());
            assertInstanceOf(DamageResult.class, applied.get(0).result());
            assertEquals(secondRequest, applied.get(0).result().request());
            assertEquals(firstRequest, applied.get(1).result().request());
            assertEquals(2, fixture.adapter.calls().size());
        }
    }
}
