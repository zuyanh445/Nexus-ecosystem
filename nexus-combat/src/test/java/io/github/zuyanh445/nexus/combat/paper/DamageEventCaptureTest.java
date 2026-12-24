package io.github.zuyanh445.nexus.combat.paper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class DamageEventCaptureTest {

    private static final UUID TARGET = UUID.fromString("00000000-0000-0000-0000-000000000701");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000702");
    private static final UUID CORRELATION = UUID.fromString("00000000-0000-0000-0000-000000000703");

    @Test
    void exactCorrelatedEventWinsOverNestedUncorrelatedEvents() {
        DamageEventCapture capture = new DamageEventCapture(TARGET, CORRELATION);
        // Nested same-entity event is observed first (for example from a listener on the outer event).
        capture.observe(TARGET, null, true, 3.0);
        capture.observe(TARGET, CORRELATION, false, 10.0);
        capture.observe(TARGET, null, false, 4.0);
        DamageEventCapture.Resolution resolution = capture.resolve();
        assertEquals(DamageEventCapture.Match.EXACT, resolution.match());
        assertEquals(new DamageEventCapture.Observation(false, 10.0), resolution.observation());
    }

    @Test
    void uncorrelatedOuterAndNestedEventsAreAmbiguousAndNeverAttributed() {
        DamageEventCapture capture = new DamageEventCapture(TARGET, CORRELATION);
        // If the server strips the context pointer, both nested and outer events are
        // uncorrelated. The old first-match capture would attribute the nested event.
        capture.observe(TARGET, null, true, 3.0);
        capture.observe(TARGET, null, false, 10.0);
        DamageEventCapture.Resolution resolution = capture.resolve();
        assertEquals(DamageEventCapture.Match.AMBIGUOUS, resolution.match());
        assertNull(resolution.observation());
    }

    @Test
    void singleUncorrelatedEventIsUsedAsFallback() {
        DamageEventCapture capture = new DamageEventCapture(TARGET, CORRELATION);
        capture.observe(TARGET, null, false, 7.5);
        DamageEventCapture.Resolution resolution = capture.resolve();
        assertEquals(DamageEventCapture.Match.FALLBACK_UNCORRELATED, resolution.match());
        assertEquals(new DamageEventCapture.Observation(false, 7.5), resolution.observation());

        DamageEventCapture cancelledCapture = new DamageEventCapture(TARGET, CORRELATION);
        cancelledCapture.observe(TARGET, null, true, 0.0);
        assertEquals(new DamageEventCapture.Observation(true, 0.0),
                cancelledCapture.resolve().observation());
    }

    @Test
    void multipleCorrelatedEventsAreAmbiguous() {
        DamageEventCapture capture = new DamageEventCapture(TARGET, CORRELATION);
        capture.observe(TARGET, CORRELATION, false, 10.0);
        capture.observe(TARGET, CORRELATION, false, 10.0);
        DamageEventCapture.Resolution resolution = capture.resolve();
        assertEquals(DamageEventCapture.Match.AMBIGUOUS, resolution.match());
        assertNull(resolution.observation());
    }

    @Test
    void eventsForOtherTargetsAndNoEventsResolveAsNone() {
        DamageEventCapture capture = new DamageEventCapture(TARGET, CORRELATION);
        capture.observe(OTHER, CORRELATION, false, 10.0);
        capture.observe(OTHER, null, true, 0.0);
        DamageEventCapture.Resolution empty = capture.resolve();
        assertEquals(DamageEventCapture.Match.NONE, empty.match());
        assertNull(empty.observation());

        capture.observe(TARGET, CORRELATION, false, 6.0);
        assertEquals(DamageEventCapture.Match.EXACT, capture.resolve().match());
    }

    @Test
    void cancellationIsCapturedAndUnusableFinalDamageIsSanitized() {
        DamageEventCapture capture = new DamageEventCapture(TARGET, CORRELATION);
        capture.observe(TARGET, CORRELATION, true, 4.0);
        DamageEventCapture.Observation cancelled = capture.resolve().observation();
        assertTrue(cancelled.cancelled());
        assertEquals(4.0, cancelled.finalDamage());

        assertEquals(0.0, DamageEventCapture.safeEventAdjustedAmount(
                new DamageEventCapture.Observation(false, 0.0)));
        assertEquals(3.5, DamageEventCapture.safeEventAdjustedAmount(
                new DamageEventCapture.Observation(false, 3.5)));
        assertNull(DamageEventCapture.safeEventAdjustedAmount(
                new DamageEventCapture.Observation(false, Double.NaN)));
        assertNull(DamageEventCapture.safeEventAdjustedAmount(
                new DamageEventCapture.Observation(false, Double.POSITIVE_INFINITY)));
        assertNull(DamageEventCapture.safeEventAdjustedAmount(
                new DamageEventCapture.Observation(false, -1.0)));
        assertNull(DamageEventCapture.safeEventAdjustedAmount(null));
    }

    @Test
    void resolutionValidatesMatchedAndUnmatchedConsistency() {
        var observation = new DamageEventCapture.Observation(false, 1.0);
        assertEquals(observation,
                new DamageEventCapture.Resolution(DamageEventCapture.Match.EXACT, observation).observation());
        assertThrows(IllegalArgumentException.class,
                () -> new DamageEventCapture.Resolution(DamageEventCapture.Match.EXACT, null));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageEventCapture.Resolution(DamageEventCapture.Match.FALLBACK_UNCORRELATED, null));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageEventCapture.Resolution(DamageEventCapture.Match.NONE, observation));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageEventCapture.Resolution(DamageEventCapture.Match.AMBIGUOUS, observation));
        assertFalse(new DamageEventCapture.Resolution(DamageEventCapture.Match.NONE, null)
                .match() == DamageEventCapture.Match.EXACT);
    }
}
