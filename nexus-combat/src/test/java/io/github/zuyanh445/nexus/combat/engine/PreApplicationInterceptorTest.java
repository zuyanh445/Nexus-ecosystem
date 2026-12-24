package io.github.zuyanh445.nexus.combat.engine;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.NexusEvent;
import io.github.zuyanh445.nexus.api.combat.CombatRegistration;
import io.github.zuyanh445.nexus.api.combat.DamageAppliedEvent;
import io.github.zuyanh445.nexus.api.combat.DamageCalculation;
import io.github.zuyanh445.nexus.api.combat.DamageCalculationEvent;
import io.github.zuyanh445.nexus.api.combat.DamageMitigationMode;
import io.github.zuyanh445.nexus.api.combat.DamagePreApplicationEvent;
import io.github.zuyanh445.nexus.api.combat.DamageRequest;
import io.github.zuyanh445.nexus.api.combat.DamageResult;
import io.github.zuyanh445.nexus.api.combat.DamageType;
import io.github.zuyanh445.nexus.api.combat.PreApplicationDecision;
import io.github.zuyanh445.nexus.api.combat.PreApplicationInterceptor;
import io.github.zuyanh445.nexus.combat.application.ApplicationOutcome;
import io.github.zuyanh445.nexus.combat.support.EngineFixture;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class PreApplicationInterceptorTest {

    private static final UUID TARGET = UUID.fromString("00000000-0000-0000-0000-000000000901");

    private static DamageRequest request() {
        return new DamageRequest(
                UUID.randomUUID(), null, null, null, TARGET, DamageType.PHYSICAL, 10.0,
                DamageRequest.DEFAULT_PROFILE_ID, Map.of(), DamageMitigationMode.PAPER_VANILLA);
    }

    private static CombatLimits limitsWithInterceptors(int maxInterceptors) {
        CombatLimits defaults = CombatLimits.defaults();
        return new CombatLimits(
                defaults.maxModifiers(),
                defaults.maxDamageTypes(),
                defaults.maxProfiles(),
                defaults.maxPendingApplications(),
                defaults.maxProfileFiles(),
                defaults.maxProfileFileBytes(),
                defaults.maxProfileCodePoints(),
                defaults.maxProfileAliases(),
                defaults.maxQueuedProfileTasks(),
                maxInterceptors);
    }

    @Test
    void noInterceptorRegisteredKeepsExistingApplicationBehavior() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            DamageRequest request = request();
            CompletableFuture<DamageResult> future = fixture.engine.apply(request);
            assertFalse(future.isDone());
            assertEquals(1, fixture.adapter.calls().size());
            fixture.adapter.completeLast(ApplicationOutcome.applied(10.0, 10.0));
            DamageResult result = future.get(1, SECONDS);
            assertEquals(DamageResult.Status.APPLIED, result.status());
            assertEquals(10.0, result.eventAdjustedAmount());
            assertEquals(10.0, result.observedHealthDelta());
            assertEquals(2, fixture.events.published().size());
            assertEquals(1, fixture.events.published(DamageCalculationEvent.class).size());
            assertEquals(1, fixture.events.published(DamageAppliedEvent.class).size());
        }
    }

    @Test
    void allowInterceptorRunsOnceBeforeAdapterAndInspectsImmutableEvent() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            AtomicInteger invocations = new AtomicInteger();
            AtomicInteger adapterCallsAtInspect = new AtomicInteger(-1);
            AtomicReference<Thread> inspectThread = new AtomicReference<>();
            AtomicReference<DamagePreApplicationEvent> seen = new AtomicReference<>();
            CombatRegistration handle = fixture.engine.registerPreApplicationInterceptor(
                    new PreApplicationInterceptor("test:allow", 0, event -> {
                        invocations.incrementAndGet();
                        adapterCallsAtInspect.set(fixture.adapter.calls().size());
                        inspectThread.set(Thread.currentThread());
                        seen.set(event);
                        return PreApplicationDecision.allow();
                    }));
            try {
                DamageRequest request = request();
                // Pure calculation never invokes pre-application interceptors.
                DamageCalculation calculation = fixture.engine.calculate(request);
                assertTrue(calculation.valid());
                assertEquals(0, invocations.get());
                assertEquals(0, fixture.adapter.calls().size());
                fixture.events.clear();

                CompletableFuture<DamageResult> future = fixture.engine.apply(request);
                assertEquals(1, invocations.get());
                assertEquals(0, adapterCallsAtInspect.get(),
                        "interceptor must run before any adapter call");
                assertSame(Thread.currentThread(), inspectThread.get());
                assertEquals(request, seen.get().request());
                assertEquals(10.0, seen.get().calculation().finalAmount(), 1.0e-9);
                assertThrows(UnsupportedOperationException.class,
                        () -> seen.get().calculation().trace().add(null));

                assertEquals(1, fixture.adapter.calls().size());
                fixture.adapter.completeLast(ApplicationOutcome.applied(10.0, 10.0));
                DamageResult result = future.get(1, SECONDS);
                assertEquals(DamageResult.Status.APPLIED, result.status());
                assertEquals(1, invocations.get(), "interceptor must not rerun on completion");
                assertEquals(2, fixture.events.published().size());
            } finally {
                handle.close();
            }
        }
    }

    @Test
    void vetoPreventsAdapterCallAndReturnsTypedVetoedOutcome() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            AtomicInteger invocations = new AtomicInteger();
            CombatRegistration handle = fixture.engine.registerPreApplicationInterceptor(
                    new PreApplicationInterceptor("test:veto", 0, event -> {
                        invocations.incrementAndGet();
                        return PreApplicationDecision.veto("target is protected");
                    }));
            try {
                DamageRequest request = request();
                CompletableFuture<DamageResult> future = fixture.engine.apply(request);
                assertTrue(future.isDone());
                DamageResult result = future.get(1, SECONDS);
                assertEquals(DamageResult.Status.VETOED, result.status());
                assertFalse(result.applied());
                assertEquals("Pre-application veto by 'test:veto': target is protected",
                        result.reason());
                assertTrue(result.calculation().valid());
                assertEquals(10.0, result.calculation().finalAmount(), 1.0e-9);
                assertNull(result.eventAdjustedAmount());
                assertNull(result.observedHealthDelta());
                assertEquals(0, fixture.adapter.calls().size(), "veto must not call the adapter");
                assertEquals(1, invocations.get());

                List<NexusEvent> published = fixture.events.published();
                assertEquals(2, published.size());
                assertInstanceOf(DamageCalculationEvent.class, published.get(0));
                DamageAppliedEvent applied =
                        assertInstanceOf(DamageAppliedEvent.class, published.get(1));
                assertEquals(result, applied.result());
                assertNull(fixture.events.published(DamageAppliedEvent.class).getFirst()
                        .result().eventAdjustedAmount());
            } finally {
                handle.close();
            }
        }
    }

    @Test
    void multipleInterceptorsRunByPriorityThenIdAndFirstVetoWins() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            List<String> called = new ArrayList<>();
            List<CombatRegistration> handles = new ArrayList<>();
            handles.add(register(fixture, called, "test:zeta", 5, PreApplicationDecision.allow()));
            handles.add(register(fixture, called, "test:veto-b", 5,
                    PreApplicationDecision.veto("blocked by b")));
            handles.add(register(fixture, called, "test:alpha", 5, PreApplicationDecision.allow()));
            handles.add(register(fixture, called, "test:early", 1, PreApplicationDecision.allow()));
            handles.add(register(fixture, called, "test:veto-a", 5,
                    PreApplicationDecision.veto("blocked by a")));
            try {
                DamageResult result = fixture.engine.apply(request()).get(1, SECONDS);
                assertEquals(DamageResult.Status.VETOED, result.status());
                assertEquals("Pre-application veto by 'test:veto-a': blocked by a", result.reason());
                assertEquals(
                        List.of("test:early", "test:alpha", "test:veto-a"), called,
                        "interceptors must run by ascending priority then ID and stop at first veto");
                assertEquals(0, fixture.adapter.calls().size());
            } finally {
                for (CombatRegistration handle : handles) {
                    handle.close();
                }
            }
        }
    }

    @Test
    void multipleAllowingInterceptorsRunInDeterministicOrderBeforeAdapter() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            List<String> called = new ArrayList<>();
            List<CombatRegistration> handles = new ArrayList<>();
            handles.add(register(fixture, called, "test:zeta", 7, PreApplicationDecision.allow()));
            handles.add(register(fixture, called, "test:alpha", 2, PreApplicationDecision.allow()));
            handles.add(register(fixture, called, "test:beta", 2, PreApplicationDecision.allow()));
            handles.add(register(fixture, called, "test:last", 9, PreApplicationDecision.allow()));
            try {
                CompletableFuture<DamageResult> future = fixture.engine.apply(request());
                assertEquals(List.of("test:alpha", "test:beta", "test:zeta", "test:last"), called);
                assertEquals(1, fixture.adapter.calls().size());
                fixture.adapter.completeLast(ApplicationOutcome.applied(10.0, 10.0));
                assertEquals(DamageResult.Status.APPLIED, future.get(1, SECONDS).status());
            } finally {
                for (CombatRegistration handle : handles) {
                    handle.close();
                }
            }
        }
    }

    @Test
    void interceptorExceptionFailsClosedWithoutAdapterCall() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            CombatRegistration handle = fixture.engine.registerPreApplicationInterceptor(
                    new PreApplicationInterceptor("test:boom", 0, event -> {
                        throw new IllegalStateException("boom");
                    }));
            try {
                DamageResult result = fixture.engine.apply(request()).get(1, SECONDS);
                assertEquals(DamageResult.Status.FAILED, result.status());
                assertEquals("Pre-application interceptor 'test:boom' failed: boom", result.reason());
                assertTrue(result.calculation().valid());
                assertNull(result.eventAdjustedAmount());
                assertNull(result.observedHealthDelta());
                assertEquals(0, fixture.adapter.calls().size());
                assertEquals(1, fixture.events.published(DamageAppliedEvent.class).size());
                assertEquals(result, fixture.events.published(DamageAppliedEvent.class)
                        .getFirst().result());
            } finally {
                handle.close();
            }
        }
    }

    @Test
    void interceptorReturningAfterElapsedLimitFailsClosedWithoutAdapterCall() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            CombatRegistration handle = fixture.engine.registerPreApplicationInterceptor(
                    new PreApplicationInterceptor("test:slow", 0, event -> {
                        try {
                            Thread.sleep(120);
                        } catch (InterruptedException error) {
                            Thread.currentThread().interrupt();
                        }
                        return PreApplicationDecision.allow();
                    }));
            try {
                DamageResult result = fixture.engine.apply(request()).get(1, SECONDS);
                assertEquals(DamageResult.Status.FAILED, result.status());
                assertEquals(
                        "Pre-application decision exceeded the elapsed-time limit of 50 ms",
                        result.reason());
                assertEquals(50L,
                        io.github.zuyanh445.nexus.api.combat.CombatApi
                                .PRE_APPLICATION_DECISION_ELAPSED_LIMIT_MILLIS);
                assertNull(result.eventAdjustedAmount());
                assertNull(result.observedHealthDelta());
                assertEquals(0, fixture.adapter.calls().size());
                assertEquals(1, fixture.events.published(DamageAppliedEvent.class).size());
            } finally {
                handle.close();
            }
        }
    }

    @Test
    void blockedInterceptorKeepsCallerThreadBlockedBeyondElapsedLimitAndFailsClosed()
            throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            CountDownLatch entered = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            AtomicInteger invocations = new AtomicInteger();
            CombatRegistration handle = fixture.engine.registerPreApplicationInterceptor(
                    new PreApplicationInterceptor("test:blocked", 0, event -> {
                        invocations.incrementAndGet();
                        entered.countDown();
                        try {
                            if (!release.await(5, SECONDS)) {
                                throw new IllegalStateException("test release latch timed out");
                            }
                        } catch (InterruptedException error) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException("test caller interrupted", error);
                        }
                        return PreApplicationDecision.allow();
                    }));
            AtomicReference<CompletableFuture<DamageResult>> futureRef = new AtomicReference<>();
            AtomicBoolean applyReturned = new AtomicBoolean();
            Thread caller = new Thread(() -> {
                futureRef.set(fixture.engine.apply(request()));
                applyReturned.set(true);
            }, "blocked-decision-caller");
            caller.setDaemon(true);
            try {
                caller.start();
                assertTrue(entered.await(2, SECONDS));
                // Synchronous contract: apply() returns only after the handler returns.
                // A blocked handler keeps the caller thread blocked, even past the
                // 50 ms elapsed-time limit.
                caller.join(200);
                assertTrue(caller.isAlive(),
                        "caller thread must stay inside apply() while the handler is blocked");
                assertFalse(applyReturned.get(), "apply() must not return before the handler returns");
                assertNull(futureRef.get(), "no future is returned until the handler returns");
                assertEquals(0, fixture.adapter.calls().size());

                release.countDown();
                caller.join(2_000);
                assertFalse(caller.isAlive());
                assertTrue(applyReturned.get());
                DamageResult result = futureRef.get().get(1, SECONDS);
                assertEquals(DamageResult.Status.FAILED, result.status());
                assertEquals(
                        "Pre-application decision exceeded the elapsed-time limit of 50 ms",
                        result.reason());
                assertEquals(1, invocations.get());
                assertNull(result.eventAdjustedAmount());
                assertNull(result.observedHealthDelta());
                assertEquals(0, fixture.adapter.calls().size());
                assertEquals(1, fixture.events.published(DamageAppliedEvent.class).size());
            } finally {
                release.countDown();
                handle.close();
                caller.join(2_000);
            }
        }
    }

    @Test
    void interceptorReturningNullFailsClosedWithoutAdapterCall() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            CombatRegistration handle = fixture.engine.registerPreApplicationInterceptor(
                    new PreApplicationInterceptor("test:null", 0, event -> null));
            try {
                DamageResult result = fixture.engine.apply(request()).get(1, SECONDS);
                assertEquals(DamageResult.Status.FAILED, result.status());
                assertEquals("Pre-application interceptor 'test:null' did not return a decision",
                        result.reason());
                assertEquals(0, fixture.adapter.calls().size());
            } finally {
                handle.close();
            }
        }
    }

    @Test
    void reentrantApplyAndCalculateFromInterceptorAreBlockedAndOuterRunsOnce() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            AtomicInteger invocations = new AtomicInteger();
            AtomicReference<CompletableFuture<DamageResult>> nestedApply = new AtomicReference<>();
            AtomicReference<DamageCalculation> nestedCalculate = new AtomicReference<>();
            CombatRegistration handle = fixture.engine.registerPreApplicationInterceptor(
                    new PreApplicationInterceptor("test:reentrant", 0, event -> {
                        invocations.incrementAndGet();
                        nestedApply.set(fixture.engine.apply(event.request()));
                        nestedCalculate.set(fixture.engine.calculate(event.request()));
                        return PreApplicationDecision.allow();
                    }));
            try {
                CompletableFuture<DamageResult> outer = fixture.engine.apply(request());
                assertEquals(1, invocations.get());
                assertTrue(nestedApply.get().isCompletedExceptionally());
                ExecutionException nestedError = assertThrows(ExecutionException.class,
                        () -> nestedApply.get().get(1, SECONDS));
                assertInstanceOf(IllegalStateException.class, nestedError.getCause());
                assertTrue(nestedError.getCause().getMessage()
                        .contains("Recursive damage submission"));
                assertFalse(nestedCalculate.get().valid());
                assertTrue(nestedCalculate.get().reason()
                        .contains("Recursive damage submission"));
                assertEquals(1, fixture.adapter.calls().size(),
                        "re-entrant apply must not schedule a second adapter call");
                fixture.adapter.completeLast(ApplicationOutcome.applied(10.0, 10.0));
                DamageResult result = outer.get(1, SECONDS);
                assertEquals(DamageResult.Status.APPLIED, result.status());
                assertEquals(1, invocations.get());
                assertEquals(1, fixture.adapter.calls().size());
                assertEquals(1, fixture.events.published(DamageCalculationEvent.class).size());
                assertEquals(1, fixture.events.published(DamageAppliedEvent.class).size());
            } finally {
                handle.close();
            }
        }
    }

    @Test
    void shutdownWhileDecisionIsPendingFailsSafelyWithoutAdapterCall() throws Exception {
        EngineFixture fixture = new EngineFixture();
        try {
            CountDownLatch entered = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            CombatRegistration handle = fixture.engine.registerPreApplicationInterceptor(
                    new PreApplicationInterceptor("test:block", 0, event -> {
                        entered.countDown();
                        try {
                            release.await(5, SECONDS);
                        } catch (InterruptedException error) {
                            Thread.currentThread().interrupt();
                        }
                        return PreApplicationDecision.allow();
                    }));
            AtomicReference<CompletableFuture<DamageResult>> futureRef = new AtomicReference<>();
            Thread caller = new Thread(
                    () -> futureRef.set(fixture.engine.apply(request())), "decision-caller");
            caller.start();
            try {
                assertTrue(entered.await(2, SECONDS));
                fixture.engine.close();
                release.countDown();
                caller.join(5_000);
                assertFalse(caller.isAlive());
                CompletableFuture<DamageResult> future = futureRef.get();
                assertTrue(future.isCompletedExceptionally());
                ExecutionException failure =
                        assertThrows(ExecutionException.class, () -> future.get(1, SECONDS));
                assertInstanceOf(IllegalStateException.class, failure.getCause());
                assertTrue(failure.getCause().getMessage().contains("disabled"));
                assertEquals(0, fixture.adapter.calls().size());
                assertEquals(1, fixture.adapter.closeCount());
                assertEquals(0, fixture.events.published(DamageAppliedEvent.class).size());
            } finally {
                release.countDown();
                handle.close();
            }
        } finally {
            fixture.close();
        }
    }

    @Test
    void vetoAndInterceptorFailureStayDistinctFromPaperCancellationAndTargetUnavailable()
            throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            CombatRegistration allow = fixture.engine.registerPreApplicationInterceptor(
                    new PreApplicationInterceptor("test:allow", 0,
                            event -> PreApplicationDecision.allow()));
            try {
                CompletableFuture<DamageResult> cancelledFuture = fixture.engine.apply(request());
                fixture.adapter.completeLast(
                        ApplicationOutcome.cancelled(0.0, "Paper damage event was cancelled"));
                DamageResult cancelled = cancelledFuture.get(1, SECONDS);
                assertEquals(DamageResult.Status.CANCELLED, cancelled.status());
                assertEquals("Paper damage event was cancelled", cancelled.reason());

                CompletableFuture<DamageResult> unavailableFuture = fixture.engine.apply(request());
                fixture.adapter.completeLast(
                        ApplicationOutcome.targetUnavailable("Target entity is not available"));
                DamageResult unavailable = unavailableFuture.get(1, SECONDS);
                assertEquals(DamageResult.Status.TARGET_UNAVAILABLE, unavailable.status());
                assertEquals("Target entity is not available", unavailable.reason());
            } finally {
                allow.close();
            }

            CombatRegistration veto = fixture.engine.registerPreApplicationInterceptor(
                    new PreApplicationInterceptor("test:veto", 0,
                            event -> PreApplicationDecision.veto("blocked")));
            try {
                int adapterCallsBefore = fixture.adapter.calls().size();
                DamageResult vetoed = fixture.engine.apply(request()).get(1, SECONDS);
                assertEquals(DamageResult.Status.VETOED, vetoed.status());
                assertEquals("Pre-application veto by 'test:veto': blocked", vetoed.reason());
                assertEquals(adapterCallsBefore, fixture.adapter.calls().size());
            } finally {
                veto.close();
            }
        }
    }

    @Test
    void registrationValidatesContractsDuplicatesLimitAndClose() {
        try (EngineFixture fixture = new EngineFixture(limitsWithInterceptors(1))) {
            CombatRegistration first = fixture.engine.registerPreApplicationInterceptor(
                    new PreApplicationInterceptor("test:one", 0,
                            event -> PreApplicationDecision.allow()));
            assertThrows(IllegalStateException.class,
                    () -> fixture.engine.registerPreApplicationInterceptor(
                            new PreApplicationInterceptor("test:one", 1,
                                    event -> PreApplicationDecision.allow())));
            assertThrows(IllegalStateException.class,
                    () -> fixture.engine.registerPreApplicationInterceptor(
                            new PreApplicationInterceptor("test:two", 0,
                                    event -> PreApplicationDecision.allow())));
            first.close();
            first.close();
            CombatRegistration second = fixture.engine.registerPreApplicationInterceptor(
                    new PreApplicationInterceptor("test:two", 0,
                            event -> PreApplicationDecision.allow()));
            second.close();

            assertThrows(IllegalArgumentException.class,
                    () -> new PreApplicationInterceptor("Bad ID", 0,
                            event -> PreApplicationDecision.allow()));
            assertThrows(IllegalArgumentException.class,
                    () -> new PreApplicationInterceptor("nexus", 0,
                            event -> PreApplicationDecision.allow()));
            assertThrows(NullPointerException.class,
                    () -> new PreApplicationInterceptor(null, 0,
                            event -> PreApplicationDecision.allow()));
            assertThrows(NullPointerException.class,
                    () -> new PreApplicationInterceptor("test:bad", 0, null));
            assertThrows(NullPointerException.class,
                    () -> fixture.engine.registerPreApplicationInterceptor(null));

            fixture.engine.close();
            assertThrows(IllegalStateException.class,
                    () -> fixture.engine.registerPreApplicationInterceptor(
                            new PreApplicationInterceptor("test:late", 0,
                                    event -> PreApplicationDecision.allow())));
        }
    }

    @Test
    void preApplicationContractsValidateAndRemainImmutable() {
        assertEquals(new PreApplicationDecision(true, ""), PreApplicationDecision.allow());
        assertEquals(new PreApplicationDecision(false, "no"), PreApplicationDecision.veto("no"));
        assertThrows(IllegalArgumentException.class,
                () -> new PreApplicationDecision(true, "unexpected"));
        assertThrows(IllegalArgumentException.class,
                () -> new PreApplicationDecision(true, " "));
        assertThrows(IllegalArgumentException.class, () -> PreApplicationDecision.veto(" "));
        assertThrows(IllegalArgumentException.class, () -> PreApplicationDecision.veto(null));
        assertThrows(IllegalArgumentException.class,
                () -> new PreApplicationDecision(false, ""));

        DamageRequest request = request();
        DamageCalculation valid = new DamageCalculation(
                DamageCalculation.Status.CALCULATED,
                10.0, 10.0, 10.0, 10.0, 10.0, List.of(), "");
        DamagePreApplicationEvent event = new DamagePreApplicationEvent(request, valid);
        assertEquals(request, event.request());
        assertEquals(valid, event.calculation());
        assertThrows(NullPointerException.class,
                () -> new DamagePreApplicationEvent(null, valid));
        assertThrows(NullPointerException.class,
                () -> new DamagePreApplicationEvent(request, null));
        assertThrows(IllegalArgumentException.class,
                () -> new DamagePreApplicationEvent(
                        request, DamageCalculation.rejected(10.0, "rejected")));

        DamageResult vetoed = new DamageResult(
                DamageResult.Status.VETOED, request, valid, null, null, "veto");
        assertFalse(vetoed.applied());
        assertEquals(DamageResult.Status.VETOED, vetoed.status());
    }

    private static CombatRegistration register(
            EngineFixture fixture,
            List<String> called,
            String id,
            int priority,
            PreApplicationDecision decision) {
        return fixture.engine.registerPreApplicationInterceptor(
                new PreApplicationInterceptor(id, priority, event -> {
                    called.add(id);
                    return decision;
                }));
    }
}
