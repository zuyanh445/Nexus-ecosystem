package io.github.zuyanh445.nexus.skills.engine;

/**
 * Internal scheduler abstraction for the skill engine.
 *
 * <p>NexusSkills provides a Paper implementation on the server thread; tests
 * provide a deterministic fake. The engine calls world, entity and player
 * operations only from tasks run or scheduled through this interface.</p>
 */
public interface SkillScheduler {

    /** True when the current thread is the server thread. */
    boolean isMainThread();

    /** Runs a task on the server thread. */
    void runOnMain(Runnable task);

    /** Runs a task on the server thread after a delay in ticks. */
    ScheduledHandle scheduleOnMain(Runnable task, long delayTicks);

    /** Current server tick for cooldown checks. */
    long currentTick();

    /** Handle for one scheduled task. */
    @FunctionalInterface
    interface ScheduledHandle {

        /** Cancels the task; idempotent and safe when the task already ran. */
        void cancel();
    }
}
