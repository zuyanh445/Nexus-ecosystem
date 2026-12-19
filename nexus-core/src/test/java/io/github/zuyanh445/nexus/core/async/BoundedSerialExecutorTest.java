package io.github.zuyanh445.nexus.core.async;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class BoundedSerialExecutorTest {

    @Test
    void rejectsSubmissionWhenQueueIsFull() throws Exception {
        BoundedSerialExecutor executor = new BoundedSerialExecutor("test-bounded", 2);
        CountDownLatch activeStarted = new CountDownLatch(1);
        CountDownLatch releaseActive = new CountDownLatch(1);
        try {
            CompletableFuture<Integer> active = executor.submit("active", () -> {
                activeStarted.countDown();
                await(releaseActive);
                return 1;
            });
            assertTrue(activeStarted.await(2, TimeUnit.SECONDS));
            CompletableFuture<Integer> queued1 = executor.submit("queued-1", () -> 2);
            CompletableFuture<Integer> queued2 = executor.submit("queued-2", () -> 3);
            CompletableFuture<Integer> rejected = executor.submit("overflow", () -> 4);

            assertTrue(rejected.isCompletedExceptionally());
            ExecutionException failure = assertThrows(ExecutionException.class,
                    () -> rejected.get(1, TimeUnit.SECONDS));
            assertInstanceOf(RejectedExecutionException.class, failure.getCause());
            assertTrue(failure.getCause().getMessage().contains("queue is full"));
            assertTrue(failure.getCause().getMessage().contains("capacity 2"));
            assertTrue(failure.getCause().getMessage().contains("overflow"));

            releaseActive.countDown();
            assertEquals(1, active.get(2, TimeUnit.SECONDS));
            assertEquals(2, queued1.get(2, TimeUnit.SECONDS));
            assertEquals(3, queued2.get(2, TimeUnit.SECONDS));
        } finally {
            releaseActive.countDown();
            assertTrue(executor.close(Duration.ofSeconds(2)));
        }
    }

    @Test
    void closeDrainsFullQueueThroughReservedStopSlot() throws Exception {
        BoundedSerialExecutor executor = new BoundedSerialExecutor("test-drain", 2);
        CountDownLatch activeStarted = new CountDownLatch(1);
        CountDownLatch releaseActive = new CountDownLatch(1);
        AtomicInteger ran = new AtomicInteger();
        CompletableFuture<Integer> active = executor.submit("active", () -> {
            activeStarted.countDown();
            await(releaseActive);
            ran.incrementAndGet();
            return 1;
        });
        assertTrue(activeStarted.await(2, TimeUnit.SECONDS));
        CompletableFuture<Integer> queued1 = executor.submit("queued-1", () -> {
            ran.incrementAndGet();
            return 2;
        });
        CompletableFuture<Integer> queued2 = executor.submit("queued-2", () -> {
            ran.incrementAndGet();
            return 3;
        });
        Thread releaser = Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(150);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            releaseActive.countDown();
        });
        try {
            long start = System.nanoTime();
            boolean closed = executor.close(Duration.ofSeconds(5));
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

            assertTrue(closed);
            assertTrue(elapsedMillis < 3000, "close took " + elapsedMillis + " ms");
            assertEquals(1, active.get(1, TimeUnit.SECONDS));
            assertEquals(2, queued1.get(1, TimeUnit.SECONDS));
            assertEquals(3, queued2.get(1, TimeUnit.SECONDS));
            assertEquals(3, ran.get());
        } finally {
            releaseActive.countDown();
            executor.close(Duration.ofMillis(100));
            releaser.join(1000);
        }
    }

    @Test
    void closeTimeoutCancelsActiveAndQueuedTasks() throws Exception {
        BoundedSerialExecutor executor = new BoundedSerialExecutor("test-timeout", 2);
        CountDownLatch activeStarted = new CountDownLatch(1);
        CountDownLatch never = new CountDownLatch(1);
        AtomicInteger queuedRan = new AtomicInteger();
        CompletableFuture<Integer> active = executor.submit("active", () -> {
            activeStarted.countDown();
            await(never);
            return 1;
        });
        assertTrue(activeStarted.await(2, TimeUnit.SECONDS));
        CompletableFuture<Integer> queued = executor.submit("queued", () -> {
            queuedRan.incrementAndGet();
            return 2;
        });

        long start = System.nanoTime();
        boolean closed = executor.close(Duration.ofMillis(100));
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertTrue(closed);
        assertTrue(elapsedMillis < 2000, "close took " + elapsedMillis + " ms");
        assertTrue(active.isCancelled());
        assertTrue(queued.isCancelled());
        assertTrue(active.isDone());
        assertTrue(queued.isDone());
        assertEquals(0, queuedRan.get());
        assertTrue(executor.submit("after-close", () -> 3).isCompletedExceptionally());
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("latch timeout");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", interrupted);
        }
    }
}
