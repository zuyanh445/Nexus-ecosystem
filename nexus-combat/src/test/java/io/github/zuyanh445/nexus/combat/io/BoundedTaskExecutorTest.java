package io.github.zuyanh445.nexus.combat.io;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import org.junit.jupiter.api.Test;

class BoundedTaskExecutorTest {

    @Test
    void submitsTasksInOrderAndCompletesFutures() throws Exception {
        BoundedTaskExecutor executor = new BoundedTaskExecutor("combat-test-io", 4);
        try {
            CompletableFuture<Integer> first = executor.submit("first", () -> 1);
            CompletableFuture<Integer> second = executor.submit("second", () -> 2);
            assertEquals(1, first.get(2, SECONDS));
            assertEquals(2, second.get(2, SECONDS));
        } finally {
            assertTrue(executor.close(Duration.ofSeconds(2)));
        }
    }

    @Test
    void rejectsSubmissionsWhenQueueIsFull() throws Exception {
        BoundedTaskExecutor executor = new BoundedTaskExecutor("combat-test-io", 1);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try {
            CompletableFuture<Integer> blocking = executor.submit("blocking", () -> {
                started.countDown();
                try {
                    if (!release.await(5, SECONDS)) {
                        throw new IllegalStateException("Timed out waiting for release");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(interrupted);
                }
                return 10;
            });
            assertTrue(started.await(2, SECONDS));
            CompletableFuture<Integer> queued = executor.submit("queued", () -> 20);

            CompletableFuture<Integer> rejected = executor.submit("rejected", () -> 30);
            assertTrue(rejected.isCompletedExceptionally());
            ExecutionException failure = assertThrows(
                    ExecutionException.class, () -> rejected.get(1, SECONDS));
            assertInstanceOf(RejectedExecutionException.class, failure.getCause());
            assertTrue(failure.getCause().getMessage().contains("capacity 1"));
            assertTrue(failure.getCause().getMessage().contains("rejected"));

            release.countDown();
            assertEquals(10, blocking.get(2, SECONDS));
            assertEquals(20, queued.get(2, SECONDS));
        } finally {
            release.countDown();
            assertTrue(executor.close(Duration.ofSeconds(2)));
        }
    }

    @Test
    void closeIsIdempotentAndRejectsNewWork() throws Exception {
        BoundedTaskExecutor executor = new BoundedTaskExecutor("combat-test-io", 2);
        CompletableFuture<String> task = executor.submit("task", () -> "done");
        assertTrue(executor.close(Duration.ofSeconds(2)));
        assertTrue(executor.close(Duration.ofSeconds(2)));
        assertEquals("done", task.get(2, SECONDS));

        CompletableFuture<String> rejected = executor.submit("late", () -> "never");
        assertTrue(rejected.isCompletedExceptionally());
        ExecutionException failure = assertThrows(
                ExecutionException.class, () -> rejected.get(1, SECONDS));
        assertInstanceOf(RejectedExecutionException.class, failure.getCause());
        assertTrue(failure.getCause().getMessage().contains("Executor is closed"));
    }

    @Test
    void closeWithShortTimeoutCancelsPendingAndInterruptsBlockedWorker() throws Exception {
        BoundedTaskExecutor executor = new BoundedTaskExecutor("combat-test-io", 2);
        CountDownLatch started = new CountDownLatch(1);
        CompletableFuture<Integer> blocking = executor.submit("blocking", () -> {
            started.countDown();
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return -1;
            }
            return 1;
        });
        assertTrue(started.await(2, SECONDS));
        CompletableFuture<Integer> queued = executor.submit("queued", () -> 2);
        assertTrue(executor.close(Duration.ofMillis(50)));
        assertTrue(blocking.isDone());
        assertTrue(blocking.isCancelled());
        assertTrue(queued.isDone());
        assertTrue(queued.isCancelled());
    }

    @Test
    void rejectsInvalidConstructorArguments() {
        assertThrows(IllegalArgumentException.class,
                () -> new BoundedTaskExecutor("combat-test-io", 0));
        assertThrows(NullPointerException.class,
                () -> new BoundedTaskExecutor(null, 1));
    }
}
