package io.github.zuyanh445.nexus.core.event;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.NexusEvent;
import io.github.zuyanh445.nexus.api.Subscription;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SimpleEventBusTest {

    private interface BaseEvent extends NexusEvent {
    }

    private record TestEvent(String value) implements BaseEvent {
    }

    private record OtherEvent() implements BaseEvent {
    }

    private record UnrelatedEvent() implements NexusEvent {
    }

    @Test
    void deliversToMatchingTypeAndSupertypeListeners() {
        SimpleEventBus bus = new SimpleEventBus(error -> {
        });
        List<String> calls = new ArrayList<>();
        Subscription base = bus.subscribe(BaseEvent.class, event -> calls.add("base:" + event.getClass().getSimpleName()));
        Subscription test = bus.subscribe(TestEvent.class, event -> calls.add("test:" + event.value()));
        Subscription unrelated = bus.subscribe(UnrelatedEvent.class, event -> calls.add("unrelated"));

        bus.publish(new TestEvent("a"));
        bus.publish(new OtherEvent());

        assertEquals(List.of("base:TestEvent", "test:a", "base:OtherEvent"), calls);
        base.close();
        test.close();
        unrelated.close();
    }

    @Test
    void subscriptionCloseIsIdempotentAndStopsDelivery() {
        SimpleEventBus bus = new SimpleEventBus(error -> {
        });
        List<String> calls = new ArrayList<>();
        Subscription subscription = bus.subscribe(TestEvent.class, event -> calls.add(event.value()));
        subscription.close();
        subscription.close();
        bus.publish(new TestEvent("ignored"));
        assertTrue(calls.isEmpty());
    }

    @Test
    void isolatesListenerFailuresAndReportsThem() {
        List<Throwable> errors = new ArrayList<>();
        SimpleEventBus bus = new SimpleEventBus(errors::add);
        List<String> calls = new ArrayList<>();
        bus.subscribe(TestEvent.class, event -> {
            calls.add("first");
            throw new IllegalStateException("boom");
        });
        bus.subscribe(TestEvent.class, event -> calls.add("second"));

        assertDoesNotThrow(() -> bus.publish(new TestEvent("x")));
        assertEquals(List.of("first", "second"), calls);
        assertEquals(1, errors.size());
        assertEquals("boom", errors.getFirst().getMessage());
    }

    @Test
    void errorHandlerFailureDoesNotStopOtherListeners() {
        SimpleEventBus bus = new SimpleEventBus(error -> {
            throw new IllegalStateException("handler failed");
        });
        List<String> calls = new ArrayList<>();
        bus.subscribe(TestEvent.class, event -> {
            throw new IllegalStateException("listener failed");
        });
        bus.subscribe(TestEvent.class, event -> calls.add("second"));

        assertDoesNotThrow(() -> bus.publish(new TestEvent("x")));
        assertEquals(List.of("second"), calls);
    }

    @Test
    void closeRejectsNewSubscriptionsAndPublishing() {
        SimpleEventBus bus = new SimpleEventBus(error -> {
        });
        List<String> calls = new ArrayList<>();
        bus.subscribe(TestEvent.class, event -> calls.add("before"));
        bus.close();
        assertThrows(IllegalStateException.class, () -> bus.publish(new TestEvent("ignored")));
        assertTrue(calls.isEmpty());
        assertThrows(IllegalStateException.class, () -> bus.publish(new TestEvent("after")));
        assertThrows(IllegalStateException.class, () -> bus.subscribe(TestEvent.class, event -> {
        }));
    }
}
