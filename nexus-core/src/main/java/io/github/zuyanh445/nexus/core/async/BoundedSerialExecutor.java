package io.github.zuyanh445.nexus.core.async;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Internal single-thread FIFO executor for bounded background I/O.
 *
 * <p>Close stops accepting work, drains queued work within the caller's
 * timeout, then cancels remaining queued futures, interrupts the worker and
 * waits for a short bounded grace period. The worker is a daemon thread. This
 * class is not part of the public Nexus API.</p>
 */
public final class BoundedSerialExecutor {

    private static final Duration FORCE_GRACE = Duration.ofMillis(200);
    private static final Task<?> STOP = new Task<>("stop", null);

    private final Object gate = new Object();
    private final Object closeLock = new Object();
    private final BlockingQueue<Task<?>> queue = new LinkedBlockingQueue<>();
    private final CountDownLatch terminated = new CountDownLatch(1);
    private final Thread worker;

    private boolean accepting = true;
    private boolean closeStarted;
    private volatile Task<?> activeTask;

    public BoundedSerialExecutor(String threadName) {
        Objects.requireNonNull(threadName, "threadName");
        worker = new Thread(this::runWorker, threadName);
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * Submits a task for FIFO execution.
     *
     * @return a future completed with the task result or failure; rejected
     *     with {@link RejectedExecutionException} after close starts
     */
    public <T> CompletableFuture<T> submit(String description, Supplier<T> work) {
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(work, "work");
        CompletableFuture<T> future = new CompletableFuture<>();
        synchronized (gate) {
            if (!accepting) {
                return CompletableFuture.failedFuture(
                        new RejectedExecutionException("Executor is closed; rejected task: " + description));
            }
            queue.add(new Task<>(description, work, future));
        }
        return future;
    }

    private void runWorker() {
        try {
            while (true) {
                Task<?> task = queue.take();
                if (task == STOP) {
                    break;
                }
                if (task.future.isCancelled()) {
                    continue;
                }
                activeTask = task;
                try {
                    complete(task);
                } finally {
                    activeTask = null;
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            activeTask = null;
            failRemaining();
            terminated.countDown();
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> void complete(Task<T> task) {
        try {
            task.future.complete(task.work.get());
        } catch (Throwable error) {
            task.future.completeExceptionally(error);
        }
    }

    private void failRemaining() {
        List<Task<?>> remaining = new ArrayList<>();
        synchronized (gate) {
            Task<?> task;
            while ((task = queue.poll()) != null) {
                if (task != STOP) {
                    remaining.add(task);
                }
            }
        }
        for (Task<?> task : remaining) {
            task.future.completeExceptionally(
                    new RejectedExecutionException("Executor closed before task ran: " + task.description));
        }
    }

    /**
     * Closes the executor with a bounded wait.
     *
     * @return true when the worker terminated before the final check
     */
    public boolean close(Duration timeout) {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must not be negative");
        }
        synchronized (closeLock) {
            synchronized (gate) {
                if (!closeStarted) {
                    closeStarted = true;
                    accepting = false;
                    queue.add(STOP);
                }
            }
            boolean interrupted = awaitTermination(timeout);
            if (terminated.getCount() == 0) {
                return true;
            }

            List<Task<?>> cancelled = new ArrayList<>();
            boolean reAddStop = false;
            synchronized (gate) {
                Task<?> task;
                while ((task = queue.poll()) != null) {
                    if (task == STOP) {
                        reAddStop = true;
                    } else {
                        cancelled.add(task);
                    }
                }
                if (reAddStop) {
                    queue.add(STOP);
                }
            }
            for (Task<?> task : cancelled) {
                task.future.cancel(false);
            }
            Task<?> active = activeTask;
            if (active != null) {
                active.future.cancel(false);
            }
            worker.interrupt();
            boolean graceInterrupted = awaitTermination(FORCE_GRACE);
            if (interrupted || graceInterrupted) {
                Thread.currentThread().interrupt();
            }
            return terminated.getCount() == 0;
        }
    }

    private boolean awaitTermination(Duration timeout) {
        long nanos;
        try {
            nanos = timeout.toNanos();
        } catch (ArithmeticException overflow) {
            nanos = Long.MAX_VALUE;
        }
        try {
            terminated.await(nanos, TimeUnit.NANOSECONDS);
            return false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return true;
        }
    }

    private static final class Task<T> {
        private final String description;
        private final Supplier<T> work;
        private final CompletableFuture<T> future;

        private Task(String description, Supplier<T> work, CompletableFuture<T> future) {
            this.description = description;
            this.work = work;
            this.future = future;
        }

        private Task(String description, Supplier<T> work) {
            this(description, work, new CompletableFuture<>());
        }
    }
}
