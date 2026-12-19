package io.github.zuyanh445.nexus.skills.support;

import io.github.zuyanh445.nexus.skills.engine.SkillScheduler;
import java.util.Comparator;
import java.util.PriorityQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Deterministic fake scheduler with manual tick advancement and a serial off-thread main queue. */
public final class FakeScheduler implements SkillScheduler, AutoCloseable {

    private final Object lock = new Object();
    private final PriorityQueue<Entry> queue = new PriorityQueue<>(
            Comparator.comparingLong(Entry::dueTick).thenComparingLong(Entry::sequence));
    private long tick;
    private long nextSequence;
    private volatile Thread mainThread = Thread.currentThread();
    private ExecutorService offThreadMain;

    @Override
    public boolean isMainThread() {
        return Thread.currentThread() == mainThread;
    }

    @Override
    public void runOnMain(Runnable task) {
        if (isMainThread()) {
            task.run();
            return;
        }
        ExecutorService executor;
        synchronized (lock) {
            if (offThreadMain == null) {
                offThreadMain = Executors.newSingleThreadExecutor(runnable -> {
                    Thread thread = new Thread(runnable, "fake-main");
                    thread.setDaemon(true);
                    return thread;
                });
            }
            executor = offThreadMain;
        }
        executor.execute(() -> {
            mainThread = Thread.currentThread();
            task.run();
        });
    }

    @Override
    public ScheduledHandle scheduleOnMain(Runnable task, long delayTicks) {
        if (delayTicks < 0) {
            throw new IllegalArgumentException("delayTicks must not be negative");
        }
        Entry entry;
        synchronized (lock) {
            entry = new Entry(tick + delayTicks, nextSequence++, task);
            queue.add(entry);
        }
        Entry scheduled = entry;
        return () -> scheduled.cancelled.set(true);
    }

    @Override
    public long currentTick() {
        synchronized (lock) {
            return tick;
        }
    }

    /** Advances fake time and runs every due non-cancelled task on the calling thread. */
    public void advanceTicks(long deltaTicks) {
        if (deltaTicks < 0) {
            throw new IllegalArgumentException("deltaTicks must not be negative");
        }
        synchronized (lock) {
            tick += deltaTicks;
        }
        while (true) {
            Entry next;
            synchronized (lock) {
                next = queue.peek();
                if (next == null || next.dueTick > tick) {
                    return;
                }
                queue.poll();
            }
            if (!next.cancelled.get()) {
                next.task.run();
            }
        }
    }

    /** Number of queued, non-cancelled delayed tasks. */
    public int pendingTaskCount() {
        synchronized (lock) {
            return (int) queue.stream().filter(entry -> !entry.cancelled.get()).count();
        }
    }

    @Override
    public void close() {
        ExecutorService executor;
        synchronized (lock) {
            executor = offThreadMain;
            offThreadMain = null;
        }
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    private record Entry(long dueTick, long sequence, Runnable task, AtomicBoolean cancelled) {
        private Entry(long dueTick, long sequence, Runnable task) {
            this(dueTick, sequence, task, new AtomicBoolean());
        }
    }
}
