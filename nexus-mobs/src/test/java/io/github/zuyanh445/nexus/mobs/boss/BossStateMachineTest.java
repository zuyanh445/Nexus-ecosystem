package io.github.zuyanh445.nexus.mobs.boss;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.mobs.BossConfig;
import io.github.zuyanh445.nexus.api.mobs.BossPhase;
import io.github.zuyanh445.nexus.api.mobs.BossStateSnapshot;
import io.github.zuyanh445.nexus.api.mobs.BossTransitionResult;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class BossStateMachineTest {

    @Test
    void transitionsOnceWhenHealthReachesOrFallsBelowThreshold() {
        BossStateMachine machine = new BossStateMachine(new BossConfig(0.5, 20));
        BossTransitionResult above = machine.evaluate(new BossStateSnapshot(0.51, 1, true, false));
        assertFalse(above.transitioned());
        assertEquals(BossPhase.PHASE_1, above.previousPhase());
        assertEquals(BossPhase.PHASE_1, above.currentPhase());
        assertEquals(0, above.totalTransitions());
        assertEquals(1, above.evaluatedTick());
        assertTrue(above.reason().contains("above"));

        BossTransitionResult atThreshold =
                machine.evaluate(new BossStateSnapshot(0.5, 2, true, false));
        assertTrue(atThreshold.transitioned());
        assertEquals(BossPhase.PHASE_1, atThreshold.previousPhase());
        assertEquals(BossPhase.PHASE_2, atThreshold.currentPhase());
        assertEquals(1, atThreshold.totalTransitions());
        assertEquals(2, atThreshold.evaluatedTick());
        assertTrue(atThreshold.reason().contains("at or below"));

        BossTransitionResult after =
                machine.evaluate(new BossStateSnapshot(0.1, 100, true, false));
        assertFalse(after.transitioned());
        assertEquals(BossPhase.PHASE_2, after.previousPhase());
        assertEquals(BossPhase.PHASE_2, after.currentPhase());
        assertEquals(1, after.totalTransitions());
    }

    @Test
    void transitionsOnZeroHealthRatio() {
        BossStateMachine machine = new BossStateMachine(new BossConfig(0.25, 0));
        BossTransitionResult result = machine.evaluate(new BossStateSnapshot(0.0, 0, true, false));
        assertTrue(result.transitioned());
        assertEquals(BossPhase.PHASE_2, result.currentPhase());
        assertEquals(1, result.totalTransitions());
    }

    @Test
    void removedAndInactiveBossesCannotTransition() {
        BossStateMachine machine = new BossStateMachine(new BossConfig(0.5, 0));
        BossTransitionResult removed =
                machine.evaluate(new BossStateSnapshot(0.0, 1, true, true));
        assertFalse(removed.transitioned());
        assertEquals(BossPhase.PHASE_1, removed.currentPhase());
        assertEquals(0, removed.totalTransitions());
        assertTrue(removed.reason().contains("removed"));

        BossTransitionResult inactive =
                machine.evaluate(new BossStateSnapshot(0.0, 2, false, false));
        assertFalse(inactive.transitioned());
        assertEquals(BossPhase.PHASE_1, inactive.currentPhase());
        assertTrue(inactive.reason().contains("inactive"));

        BossTransitionResult active =
                machine.evaluate(new BossStateSnapshot(0.0, 3, true, false));
        assertTrue(active.transitioned());
        assertEquals(BossPhase.PHASE_2, active.currentPhase());
    }

    @Test
    void largeHealthChangeAndRepeatedSnapshotsCauseSingleTransition() {
        BossStateMachine machine = new BossStateMachine(new BossConfig(0.5, 10));
        assertFalse(machine.evaluate(new BossStateSnapshot(1.0, 1, true, false)).transitioned());
        BossStateSnapshot low = new BossStateSnapshot(0.0, 2, true, false);
        BossTransitionResult first = machine.evaluate(low);
        assertTrue(first.transitioned());
        assertEquals(1, first.totalTransitions());
        BossTransitionResult repeated = machine.evaluate(low);
        assertFalse(repeated.transitioned());
        assertEquals(BossPhase.PHASE_2, repeated.currentPhase());
        assertEquals(1, repeated.totalTransitions());
        BossTransitionResult sameTick = machine.evaluate(new BossStateSnapshot(0.0, 2, true, false));
        assertFalse(sameTick.transitioned());
        assertEquals(1, sameTick.totalTransitions());
        BossTransitionResult evenLower =
                machine.evaluate(new BossStateSnapshot(0.0, 3, true, false));
        assertFalse(evenLower.transitioned());
        assertEquals(BossPhase.PHASE_2, evenLower.currentPhase());
    }

    @Test
    void repeatedEvaluationOfSameNonTransitioningSnapshotIsIdempotent() {
        BossStateMachine machine = new BossStateMachine(new BossConfig(0.5, 0));
        BossStateSnapshot snapshot = new BossStateSnapshot(0.75, 7, true, false);
        BossTransitionResult first = machine.evaluate(snapshot);
        BossTransitionResult second = machine.evaluate(snapshot);
        assertEquals(first, second);
        assertFalse(second.transitioned());
        assertEquals(0, second.totalTransitions());
    }

    @Test
    void cooldownIsAcceptedAndFirstTransitionStillOccurs() {
        BossStateMachine zeroCooldown = new BossStateMachine(new BossConfig(0.5, 0));
        assertTrue(zeroCooldown.evaluate(new BossStateSnapshot(0.5, 0, true, false)).transitioned());

        BossStateMachine longCooldown =
                new BossStateMachine(new BossConfig(0.5, BossConfig.MAX_COOLDOWN_TICKS));
        BossTransitionResult result =
                longCooldown.evaluate(new BossStateSnapshot(0.5, 0, true, false));
        assertTrue(result.transitioned());
        assertEquals(BossPhase.PHASE_2, result.currentPhase());
        assertThrows(IllegalArgumentException.class, () -> new BossConfig(0.5, -1));
    }

    @Test
    void resultsAreDeterministicAcrossIndependentMachines() {
        BossStateMachine first = new BossStateMachine(new BossConfig(0.4, 5));
        BossStateMachine second = new BossStateMachine(new BossConfig(0.4, 5));
        List<BossStateSnapshot> snapshots = List.of(
                new BossStateSnapshot(1.0, 1, true, false),
                new BossStateSnapshot(0.8, 2, false, false),
                new BossStateSnapshot(0.4, 3, true, true),
                new BossStateSnapshot(0.4, 4, true, false),
                new BossStateSnapshot(0.1, 5, true, false),
                new BossStateSnapshot(0.0, 50, true, false));
        for (BossStateSnapshot snapshot : snapshots) {
            assertEquals(first.evaluate(snapshot), second.evaluate(snapshot));
        }
    }

    @Test
    void concurrentEvaluationTransitionsOnlyOnce() throws Exception {
        BossStateMachine machine = new BossStateMachine(new BossConfig(0.5, 0));
        BossStateSnapshot snapshot = new BossStateSnapshot(0.25, 9, true, false);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            CountDownLatch ready = new CountDownLatch(4);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<BossTransitionResult>> futures = new ArrayList<>();
            for (int index = 0; index < 4; index++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return machine.evaluate(snapshot);
                }));
            }
            assertTrue(ready.await(5, SECONDS));
            go.countDown();
            int transitions = 0;
            for (Future<BossTransitionResult> future : futures) {
                if (future.get(5, SECONDS).transitioned()) {
                    transitions++;
                }
            }
            assertEquals(1, transitions);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void rejectsNullArguments() {
        assertThrows(NullPointerException.class, () -> new BossStateMachine(null));
        BossStateMachine machine = new BossStateMachine(new BossConfig(0.5, 0));
        assertThrows(NullPointerException.class, () -> machine.evaluate(null));
    }
}
