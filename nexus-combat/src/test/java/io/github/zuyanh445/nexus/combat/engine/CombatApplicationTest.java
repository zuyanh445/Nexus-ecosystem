package io.github.zuyanh445.nexus.combat.engine;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.Subscription;
import io.github.zuyanh445.nexus.api.combat.CombatApi;
import io.github.zuyanh445.nexus.api.combat.CombatRegistration;
import io.github.zuyanh445.nexus.api.combat.DamageAppliedEvent;
import io.github.zuyanh445.nexus.api.combat.DamageCalculation;
import io.github.zuyanh445.nexus.api.combat.DamageCalculationEvent;
import io.github.zuyanh445.nexus.api.combat.DamageMitigationMode;
import io.github.zuyanh445.nexus.api.combat.DamageModifier;
import io.github.zuyanh445.nexus.api.combat.DamageRequest;
import io.github.zuyanh445.nexus.api.combat.DamageResult;
import io.github.zuyanh445.nexus.api.combat.DamageType;
import io.github.zuyanh445.nexus.combat.application.ApplicationOutcome;
import io.github.zuyanh445.nexus.combat.support.EngineFixture;
import io.github.zuyanh445.nexus.combat.support.TestEventBus;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class CombatApplicationTest {

    private static final UUID TARGET = UUID.fromString("00000000-0000-0000-0000-000000000301");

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
    void invalidCalculationIsRejectedWithEventsAndNoAdapterCall() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            DamageRequest request = new DamageRequest(
                    UUID.randomUUID(), null, null, null, TARGET, DamageType.PHYSICAL, 10.0,
                    "nexus:missing", Map.of(), DamageMitigationMode.PAPER_VANILLA);
            CompletableFuture<DamageResult> future = fixture.engine.apply(request);
            assertTrue(future.isDone());
            DamageResult result = future.get(1, SECONDS);
            assertEquals(DamageResult.Status.INVALID, result.status());
            assertSame(request, result.request());
            assertNotNull(result.calculation());
            assertFalse(result.calculation().valid());
            assertTrue(result.reason().contains("Unknown combat profile: nexus:missing"));
            assertNull(result.eventAdjustedAmount());
            assertNull(result.observedHealthDelta());
            assertTrue(fixture.adapter.calls().isEmpty());

            assertEquals(2, fixture.events.published().size());
            DamageCalculationEvent calculationEvent =
                    assertInstanceOf(DamageCalculationEvent.class, fixture.events.published().get(0));
            assertSame(request, calculationEvent.request());
            assertFalse(calculationEvent.calculation().valid());
            DamageAppliedEvent appliedEvent =
                    assertInstanceOf(DamageAppliedEvent.class, fixture.events.published().get(1));
            assertEquals(result, appliedEvent.result());
        }
    }

    @Test
    void nexusCustomModeIsCalculationOnlyAndApplyIsRejected() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            DamageRequest request = DamageRequest.simple(
                    TARGET, DamageType.PHYSICAL, 10.0, DamageMitigationMode.NEXUS_CUSTOM);
            DamageCalculation calculation = fixture.engine.calculate(request);
            assertTrue(calculation.valid());
            assertEquals(10.0, calculation.finalAmount(), 1.0e-9);

            DamageResult result = fixture.engine.apply(request).get(1, SECONDS);
            assertEquals(DamageResult.Status.INVALID, result.status());
            assertNotNull(result.calculation());
            assertTrue(result.calculation().valid());
            assertEquals("NEXUS_CUSTOM mitigation is calculation-only and cannot be applied",
                    result.reason());
            assertNull(result.eventAdjustedAmount());
            assertNull(result.observedHealthDelta());
            assertTrue(fixture.adapter.calls().isEmpty());
        }
    }

    @Test
    void appliedResultReportsEventAdjustedAmountAndHealthDeltaSeparately() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            DamageRequest request = request();
            CompletableFuture<DamageResult> future = fixture.engine.apply(request);
            assertFalse(future.isDone());
            assertEquals(1, fixture.adapter.calls().size());
            var call = fixture.adapter.lastCall();
            assertSame(request, call.request);
            assertEquals(10.0, call.calculation.finalAmount(), 1.0e-9);
            assertEquals(1, fixture.events.published().size());
            DamageCalculationEvent calculationEvent =
                    assertInstanceOf(DamageCalculationEvent.class, fixture.events.published().get(0));
            assertTrue(calculationEvent.calculation().valid());

            call.complete(ApplicationOutcome.applied(7.0, 4.0));
            assertTrue(future.isDone());
            DamageResult result = future.get(1, SECONDS);
            assertEquals(DamageResult.Status.APPLIED, result.status());
            assertSame(request, result.request());
            assertEquals(10.0, result.calculation().finalAmount(), 1.0e-9);
            assertEquals(7.0, result.eventAdjustedAmount());
            assertEquals(4.0, result.observedHealthDelta());
            assertEquals("", result.reason());

            // Duplicate completion attempts are ignored.
            call.complete(ApplicationOutcome.failed("late"));
            assertEquals(DamageResult.Status.APPLIED, result.status());

            assertEquals(2, fixture.events.published().size());
            DamageAppliedEvent appliedEvent =
                    assertInstanceOf(DamageAppliedEvent.class, fixture.events.published().get(1));
            assertEquals(result, appliedEvent.result());
        }
    }

    @Test
    void appliedResultWithUnknownObservationsKeepsNulls() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            CompletableFuture<DamageResult> future = fixture.engine.apply(request());
            fixture.adapter.completeLast(ApplicationOutcome.applied(null, null));
            DamageResult result = future.get(1, SECONDS);
            assertEquals(DamageResult.Status.APPLIED, result.status());
            assertEquals(10.0, result.calculation().finalAmount(), 1.0e-9);
            assertNull(result.eventAdjustedAmount());
            assertNull(result.observedHealthDelta());
        }
    }

    @Test
    void targetUnavailableCancelledAndFailedOutcomesArePreserved() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            CompletableFuture<DamageResult> unavailableFuture = fixture.engine.apply(request());
            fixture.adapter.completeLast(
                    ApplicationOutcome.targetUnavailable("Target entity is not available"));
            DamageResult unavailable = unavailableFuture.get(1, SECONDS);
            assertEquals(DamageResult.Status.TARGET_UNAVAILABLE, unavailable.status());
            assertNotNull(unavailable.calculation());
            assertEquals("Target entity is not available", unavailable.reason());
            assertNull(unavailable.eventAdjustedAmount());
            assertNull(unavailable.observedHealthDelta());

            CompletableFuture<DamageResult> cancelledFuture = fixture.engine.apply(request());
            fixture.adapter.completeLast(
                    ApplicationOutcome.cancelled(0.0, "Paper damage event was cancelled"));
            DamageResult cancelled = cancelledFuture.get(1, SECONDS);
            assertEquals(DamageResult.Status.CANCELLED, cancelled.status());
            assertNotNull(cancelled.calculation());
            assertEquals("Paper damage event was cancelled", cancelled.reason());
            assertNull(cancelled.eventAdjustedAmount());
            assertEquals(0.0, cancelled.observedHealthDelta());

            CompletableFuture<DamageResult> failedFuture = fixture.engine.apply(request());
            fixture.adapter.completeLast(ApplicationOutcome.failed("entity retired"));
            DamageResult failed = failedFuture.get(1, SECONDS);
            assertEquals(DamageResult.Status.FAILED, failed.status());
            assertNotNull(failed.calculation());
            assertEquals("entity retired", failed.reason());
            assertNull(failed.eventAdjustedAmount());
            assertNull(failed.observedHealthDelta());

            CompletableFuture<DamageResult> ambiguousFuture = fixture.engine.apply(request());
            fixture.adapter.completeLast(ApplicationOutcome.failed(
                    "Paper damage event attribution was ambiguous", 1.5));
            DamageResult ambiguous = ambiguousFuture.get(1, SECONDS);
            assertEquals(DamageResult.Status.FAILED, ambiguous.status());
            assertNotNull(ambiguous.calculation());
            assertEquals("Paper damage event attribution was ambiguous", ambiguous.reason());
            assertNull(ambiguous.eventAdjustedAmount());
            assertEquals(1.5, ambiguous.observedHealthDelta());
        }
    }

    @Test
    void adapterSchedulingFailureAndNullHandleCompleteFailedWithoutLeakingCapacity()
            throws Exception {
        try (EngineFixture fixture = new EngineFixture(limitsWithPending(1))) {
            fixture.adapter.failApply(new IllegalStateException("scheduler down"));
            DamageResult failed = fixture.engine.apply(request()).get(1, SECONDS);
            assertEquals(DamageResult.Status.FAILED, failed.status());
            assertNotNull(failed.calculation());
            assertTrue(failed.reason().contains("Failed to schedule damage application"));
            assertTrue(failed.reason().contains("scheduler down"));
            assertNull(failed.eventAdjustedAmount());
            assertNull(failed.observedHealthDelta());
            assertTrue(fixture.adapter.calls().isEmpty());

            fixture.adapter.failApply(null);
            fixture.adapter.returnNullHandle(true);
            DamageResult nullHandle = fixture.engine.apply(request()).get(1, SECONDS);
            assertEquals(DamageResult.Status.FAILED, nullHandle.status());
            assertTrue(nullHandle.reason().contains("did not return a cancellation handle"));
            assertNull(nullHandle.eventAdjustedAmount());
            assertNull(nullHandle.observedHealthDelta());
            assertEquals(1, fixture.adapter.calls().size());

            // The single pending slot is free again.
            fixture.adapter.returnNullHandle(false);
            CompletableFuture<DamageResult> pending = fixture.engine.apply(request());
            assertFalse(pending.isDone());
            fixture.adapter.completeLast(ApplicationOutcome.applied(9.0, 9.0));
            assertEquals(DamageResult.Status.APPLIED, pending.get(1, SECONDS).status());
        }
    }

    @Test
    void pendingApplicationCapacityIsExplicitAndReleasedOnCompletion() throws Exception {
        try (EngineFixture fixture = new EngineFixture(limitsWithPending(2))) {
            CompletableFuture<DamageResult> first = fixture.engine.apply(request());
            CompletableFuture<DamageResult> second = fixture.engine.apply(request());
            assertFalse(first.isDone());
            assertFalse(second.isDone());
            assertEquals(2, fixture.adapter.calls().size());

            DamageResult rejected = fixture.engine.apply(request()).get(1, SECONDS);
            assertEquals(DamageResult.Status.FAILED, rejected.status());
            assertNotNull(rejected.calculation());
            assertEquals("Pending damage application limit reached (maximum 2)",
                    rejected.reason());
            assertNull(rejected.eventAdjustedAmount());
            assertNull(rejected.observedHealthDelta());
            assertEquals(2, fixture.adapter.calls().size(), "capacity rejection must not call adapter");

            fixture.adapter.complete(0, ApplicationOutcome.applied(5.0, 5.0));
            assertEquals(DamageResult.Status.APPLIED, first.get(1, SECONDS).status());
            CompletableFuture<DamageResult> third = fixture.engine.apply(request());
            assertFalse(third.isDone());
            assertEquals(3, fixture.adapter.calls().size());

            fixture.adapter.complete(1, ApplicationOutcome.applied(5.0, 5.0));
            fixture.adapter.complete(2, ApplicationOutcome.applied(5.0, 5.0));
            assertEquals(DamageResult.Status.APPLIED, second.get(1, SECONDS).status());
            assertEquals(DamageResult.Status.APPLIED, third.get(1, SECONDS).status());
        }
    }

    @Test
    void synchronousAdapterCompletionCancelsReturnedHandle() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            fixture.adapter.completeImmediately(ApplicationOutcome.applied(8.0, 3.0));
            CompletableFuture<DamageResult> future = fixture.engine.apply(request());
            assertTrue(future.isDone());
            DamageResult result = future.get(1, SECONDS);
            assertEquals(DamageResult.Status.APPLIED, result.status());
            assertEquals(8.0, result.eventAdjustedAmount());
            assertEquals(3.0, result.observedHealthDelta());
            assertEquals(1, fixture.adapter.cancelCount());
        }
    }

    @Test
    void closeCompletesPendingApplicationsFailedCancelsHandlesAndRejectsNewWork()
            throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            CompletableFuture<DamageResult> first = fixture.engine.apply(request());
            CompletableFuture<DamageResult> second = fixture.engine.apply(request());
            assertFalse(first.isDone());
            assertFalse(second.isDone());
            fixture.events.clear();

            fixture.engine.close();

            DamageResult firstResult = first.get(1, SECONDS);
            DamageResult secondResult = second.get(1, SECONDS);
            for (DamageResult result : List.of(firstResult, secondResult)) {
                assertEquals(DamageResult.Status.FAILED, result.status());
                assertEquals("NexusCombat is disabled", result.reason());
                assertNotNull(result.calculation());
                assertNull(result.eventAdjustedAmount());
                assertNull(result.observedHealthDelta());
            }
            assertEquals(2, fixture.adapter.cancelCount());
            assertEquals(1, fixture.adapter.closeCount());
            assertEquals(2, fixture.events.published().size());
            for (DamageAppliedEvent event : fixture.events.published(DamageAppliedEvent.class)) {
                assertEquals(DamageResult.Status.FAILED, event.result().status());
                assertEquals("NexusCombat is disabled", event.result().reason());
            }

            fixture.engine.close();
            assertEquals(1, fixture.adapter.closeCount(), "close must be idempotent");

            CompletableFuture<DamageResult> afterClose = fixture.engine.apply(request());
            assertTrue(afterClose.isCompletedExceptionally());
            ExecutionException failure = assertThrows(ExecutionException.class,
                    () -> afterClose.get(1, SECONDS));
            assertInstanceOf(IllegalStateException.class, failure.getCause());
            assertTrue(failure.getCause().getMessage().contains("disabled"));
            assertEquals(2, fixture.adapter.calls().size(), "closed engine must not call adapter");

            DamageCalculation calculation = fixture.engine.calculate(
                    DamageRequest.simple(TARGET, DamageType.PHYSICAL, 1.0));
            assertFalse(calculation.valid());
            assertTrue(calculation.reason().contains("disabled"));
            assertThrows(IllegalStateException.class, () -> fixture.engine.registerModifier(
                    new DamageModifier(
                            "test:late", 0, DamageModifier.Scope.GLOBAL, null,
                            DamageModifier.Operation.ADDITIVE,
                            request -> 1.0)));
            assertThrows(IllegalStateException.class,
                    () -> fixture.engine.registerDamageType(new DamageType("example:late")));
        }
    }

    @Test
    void eventsArePublishedOnCalculationAndCompletionThreads() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            AtomicReference<Thread> calculationThread = new AtomicReference<>();
            AtomicReference<Thread> appliedThread = new AtomicReference<>();
            Subscription calculationSubscription = fixture.events.subscribe(
                    DamageCalculationEvent.class,
                    event -> calculationThread.set(Thread.currentThread()));
            Subscription appliedSubscription = fixture.events.subscribe(
                    DamageAppliedEvent.class,
                    event -> appliedThread.set(Thread.currentThread()));
            try {
                AtomicReference<CompletableFuture<DamageResult>> futureRef = new AtomicReference<>();
                Thread caller = new Thread(
                        () -> futureRef.set(fixture.engine.apply(request())), "calc-caller");
                caller.start();
                caller.join(5_000);
                assertFalse(caller.isAlive());
                CompletableFuture<DamageResult> future = futureRef.get();
                assertNotNull(future);
                assertEquals("calc-caller", calculationThread.get().getName());
                assertNull(appliedThread.get());

                fixture.adapter.completeLast(ApplicationOutcome.applied(6.0, 6.0));
                DamageResult result = future.get(1, SECONDS);
                assertEquals(DamageResult.Status.APPLIED, result.status());
                assertSame(Thread.currentThread(), appliedThread.get());
            } finally {
                calculationSubscription.close();
                appliedSubscription.close();
            }
        }
    }
}
