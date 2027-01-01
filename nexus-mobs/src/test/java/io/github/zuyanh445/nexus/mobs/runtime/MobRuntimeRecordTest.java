package io.github.zuyanh445.nexus.mobs.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.mobs.BossPhase;
import io.github.zuyanh445.nexus.api.mobs.BossTransitionResult;
import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import io.github.zuyanh445.nexus.mobs.support.MobTestSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class MobRuntimeRecordTest {

    private static MobRuntimeRecord record(MobDefinition definition) {
        return new MobRuntimeRecord(
                UUID.randomUUID(),
                new MobIdentity(definition.id(), UUID.randomUUID()),
                definition,
                "world");
    }

    @Test
    void nonBossRecordHasNoPhaseAndNeverEvaluatesTransitions() {
        MobRuntimeRecord record = record(MobTestSupport.mob("example:scout"));
        assertFalse(record.boss());
        assertEquals(null, record.phase());
        assertEquals(null, record.snapshot().phase());
        assertTrue(record.evaluateBoss(0.1, 1, true, false).isEmpty());
    }

    @Test
    void bossRecordTransitionsOnceAtThresholdAndKeepsPhase() {
        MobRuntimeRecord record = record(MobTestSupport.boss("example:boss", 0.5));
        assertTrue(record.boss());
        assertEquals(BossPhase.PHASE_1, record.phase());
        assertEquals(BossPhase.PHASE_1, record.snapshot().phase());

        BossTransitionResult above = record.evaluateBoss(0.51, 10, true, false).orElseThrow();
        assertFalse(above.transitioned());
        assertEquals(BossPhase.PHASE_1, above.currentPhase());
        assertEquals(0, above.totalTransitions());
        assertEquals(BossPhase.PHASE_1, record.phase());

        BossTransitionResult transition = record.evaluateBoss(0.5, 20, true, false).orElseThrow();
        assertTrue(transition.transitioned());
        assertEquals(BossPhase.PHASE_1, transition.previousPhase());
        assertEquals(BossPhase.PHASE_2, transition.currentPhase());
        assertEquals(1, transition.totalTransitions());
        assertEquals(BossPhase.PHASE_2, record.phase());
        assertEquals(BossPhase.PHASE_2, record.snapshot().phase());

        BossTransitionResult repeated = record.evaluateBoss(0.5, 20, true, false).orElseThrow();
        assertFalse(repeated.transitioned());
        assertEquals(BossPhase.PHASE_2, repeated.currentPhase());
        assertEquals(1, repeated.totalTransitions());
        BossTransitionResult largeDrop = record.evaluateBoss(0.0, 30, true, false).orElseThrow();
        assertFalse(largeDrop.transitioned());
        assertEquals(BossPhase.PHASE_2, largeDrop.currentPhase());
    }

    @Test
    void removedInactiveAndAlreadySecondPhaseBossesDoNotTransition() {
        MobRuntimeRecord removed = record(MobTestSupport.boss("example:removed", 0.5));
        BossTransitionResult removedResult = removed.evaluateBoss(0.0, 1, true, true).orElseThrow();
        assertFalse(removedResult.transitioned());
        assertEquals("Boss is removed", removedResult.reason());
        assertEquals(BossPhase.PHASE_1, removed.phase());

        MobRuntimeRecord inactive = record(MobTestSupport.boss("example:inactive", 0.5));
        BossTransitionResult inactiveResult = inactive.evaluateBoss(0.0, 1, false, false).orElseThrow();
        assertFalse(inactiveResult.transitioned());
        assertEquals("Boss is inactive", inactiveResult.reason());
        assertEquals(BossPhase.PHASE_1, inactive.phase());
    }

    @Test
    void markedRemovedRecordCannotTransition() {
        MobRuntimeRecord record = record(MobTestSupport.boss("example:boss", 0.5));
        assertFalse(record.isRemoved());
        record.markRemoved();
        assertTrue(record.isRemoved());
        BossTransitionResult result = record.evaluateBoss(0.0, 5, true, false).orElseThrow();
        assertFalse(result.transitioned());
        assertEquals("Boss is removed", result.reason());
        assertEquals(BossPhase.PHASE_1, record.phase());
    }

    @Test
    void concurrentEvaluationProducesAtMostOneTransition() throws Exception {
        MobRuntimeRecord record = record(MobTestSupport.boss("example:boss", 0.5));
        int threads = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger transitions = new AtomicInteger();
        List<Throwable> errors = java.util.Collections.synchronizedList(new ArrayList<>());
        List<Thread> workers = new ArrayList<>();
        for (int index = 0; index < threads; index++) {
            Thread worker = new Thread(() -> {
                try {
                    start.await(5, TimeUnit.SECONDS);
                    BossTransitionResult result =
                            record.evaluateBoss(0.4, 50, true, false).orElseThrow();
                    if (result.transitioned()) {
                        transitions.incrementAndGet();
                    }
                } catch (Throwable error) {
                    errors.add(error);
                }
            });
            workers.add(worker);
            executor.execute(worker);
        }
        start.countDown();
        executor.shutdown();
        assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        assertTrue(errors.isEmpty(), () -> "errors: " + errors);
        assertEquals(1, transitions.get());
        assertEquals(BossPhase.PHASE_2, record.phase());
    }
}
