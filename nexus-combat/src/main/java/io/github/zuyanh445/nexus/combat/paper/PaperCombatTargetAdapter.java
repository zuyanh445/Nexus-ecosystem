package io.github.zuyanh445.nexus.combat.paper;

import io.github.zuyanh445.nexus.api.combat.DamageCalculation;
import io.github.zuyanh445.nexus.api.combat.DamageRequest;
import io.github.zuyanh445.nexus.combat.application.ApplicationOutcome;
import io.github.zuyanh445.nexus.combat.application.CombatTargetAdapter;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.pointer.Pointer;
import org.bukkit.Server;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.Damageable;
import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.plugin.Plugin;

/**
 * Paper damage application adapter.
 *
 * <p>Threading contract:</p>
 * <ul>
 *   <li>{@link #apply} may be called from any thread. It never accesses a
 *       Bukkit entity directly. It registers the application and schedules a
 *       global-region task.</li>
 *   <li>The global-region scheduler task resolves the target UUID, checks
 *       entity validity and a {@link Damageable} target, then schedules at
 *       most one entity-scheduler task.</li>
 *   <li>The entity-scheduler task (the target's region thread, or the main
 *       thread on standard Paper) re-checks validity, reads health, and
 *       dispatches {@link Damageable#damage(double, DamageSource)} at most
 *       once per application with Paper's {@code minecraft:generic} damage
 *       type. It reads health again and completes the outcome.</li>
 *   <li>Each {@code DamageSource} carries a unique correlation id in its
 *       Adventure damage context. The {@link EntityDamageEvent} monitor
 *       listener runs on the thread firing the event and records only events
 *       that match the active capture's target and correlation id. If the
 *       server strips the context pointer, it falls back only when exactly
 *       one uncorrelated event for the target was observed during the
 *       synchronous call. Two or more uncorrelated events are treated as
 *       ambiguous and are not attributed to the request, so nested
 *       same-entity events cannot be reported as this request's event-adjusted
 *       amount.</li>
 * </ul>
 *
 * <p>No blocking waits, sleeps or I/O run on a Paper scheduler thread. The
 * normal Paper damage path is used, so listeners may cancel or modify damage
 * and vanilla armor, potion effects and invulnerability still apply. Paper
 * does not expose a reliable field that distinguishes invulnerability-frame
 * rejection from other pre-event rejections; results report only the observed
 * event and measured health delta and never claim health loss from a call
 * alone.</p>
 */
public final class PaperCombatTargetAdapter implements CombatTargetAdapter, Listener {

    /** Adventure pointer key used to correlate the exact DamageSource to one application. */
    private static final Pointer<UUID> CORRELATION_POINTER =
            Pointer.pointer(UUID.class, Key.key("nexus", "combat_application"));
    private static final long CORRELATION_MSB = 0x4E45585553434F4DL;

    private final Plugin plugin;
    private final Server server;
    private final Set<PaperApplication> activeApplications = ConcurrentHashMap.newKeySet();
    private final ThreadLocal<DamageEventCapture> activeCapture = new ThreadLocal<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicLong correlationSequence = new AtomicLong();

    public PaperCombatTargetAdapter(Plugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.server = Objects.requireNonNull(plugin.getServer(), "server");
        server.getPluginManager().registerEvents(this, plugin);
    }

    @Override
    public ApplyHandle apply(
            DamageRequest request,
            DamageCalculation calculation,
            Consumer<ApplicationOutcome> completion) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(calculation, "calculation");
        Objects.requireNonNull(completion, "completion");
        if (closed.get()) {
            completion.accept(ApplicationOutcome.failed("NexusCombat is disabled"));
            return () -> {
            };
        }
        UUID correlationId = new UUID(CORRELATION_MSB, correlationSequence.incrementAndGet());
        PaperApplication application =
                new PaperApplication(request, calculation, completion, correlationId);
        activeApplications.add(application);
        if (closed.get()) {
            application.finish(ApplicationOutcome.failed("NexusCombat is disabled"));
            return () -> {
            };
        }
        try {
            ScheduledTask globalTask = server.getGlobalRegionScheduler().run(plugin, scheduledTask -> {
                if (!application.isStopped()) {
                    resolveAndSchedule(application);
                }
            });
            if (globalTask == null) {
                application.finish(ApplicationOutcome.failed(
                        "Paper global region scheduler did not accept the damage application"));
            } else {
                application.setGlobalTask(globalTask);
            }
        } catch (RuntimeException error) {
            application.finish(ApplicationOutcome.failed(
                    "Failed to schedule damage application: " + message(error)));
        }
        return application::cancel;
    }

    private void resolveAndSchedule(PaperApplication application) {
        if (closed.get() || application.isStopped()) {
            return;
        }
        Entity entity;
        try {
            entity = server.getEntity(application.request.targetId());
        } catch (RuntimeException error) {
            application.finish(ApplicationOutcome.failed(
                    "Failed to resolve target entity: " + message(error)));
            return;
        }
        if (entity == null || !entity.isValid() || entity.isDead()) {
            application.finish(ApplicationOutcome.targetUnavailable(
                    "Target entity is not available"));
            return;
        }
        if (!(entity instanceof Damageable damageable)) {
            application.finish(ApplicationOutcome.targetUnavailable(
                    "Target entity is not damageable"));
            return;
        }
        if (!application.beginEntitySchedule()) {
            return;
        }
        ScheduledTask entityTask;
        try {
            entityTask = entity.getScheduler().run(
                    plugin,
                    scheduledTask -> executeDamage(application, damageable),
                    () -> application.finish(ApplicationOutcome.targetUnavailable(
                            "Target entity was removed before damage application")));
        } catch (RuntimeException error) {
            application.finish(ApplicationOutcome.failed(
                    "Failed to schedule entity damage task: " + message(error)));
            return;
        }
        if (entityTask == null) {
            application.finish(ApplicationOutcome.targetUnavailable(
                    "Target entity scheduler is retired"));
        } else {
            application.setEntityTask(entityTask);
        }
    }

    private void executeDamage(PaperApplication application, Damageable damageable) {
        if (closed.get() || application.isStopped()) {
            return;
        }
        if (!application.beginDamageDispatch()) {
            return;
        }
        if (!damageable.isValid() || damageable.isDead()) {
            application.finish(ApplicationOutcome.targetUnavailable(
                    "Target entity is not available"));
            return;
        }
        double before;
        try {
            before = damageable.getHealth();
        } catch (RuntimeException error) {
            application.finish(ApplicationOutcome.failed(
                    "Failed to read target health before damage: " + message(error)));
            return;
        }
        if (!Double.isFinite(before) || before < 0.0) {
            application.finish(ApplicationOutcome.failed(
                    "Target health is not a finite non-negative value"));
            return;
        }
        double amount = application.calculation.finalAmount();
        if (amount <= 0.0) {
            application.finish(ApplicationOutcome.cancelled(
                    0.0, "Calculated damage is zero; no damage was applied"));
            return;
        }
        DamageSource damageSource;
        try {
            DamageSource.Builder builder = DamageSource.builder(org.bukkit.damage.DamageType.GENERIC)
                    .withDamageContext(pointers -> pointers.withStatic(
                            CORRELATION_POINTER, application.correlationId));
            damageSource = builder.build();
        } catch (RuntimeException error) {
            application.finish(ApplicationOutcome.failed(
                    "Failed to create Paper damage source: " + message(error)));
            return;
        }
        if (closed.get() || application.isStopped()) {
            return;
        }
        DamageEventCapture capture =
                new DamageEventCapture(application.request.targetId(), application.correlationId);
        try {
            activeCapture.set(capture);
            damageable.damage(amount, damageSource);
        } catch (RuntimeException error) {
            application.finish(ApplicationOutcome.failed(
                    "Paper damage application failed: " + message(error)));
            return;
        } finally {
            activeCapture.remove();
        }
        Double healthDelta = measureHealthDelta(damageable, before);
        DamageEventCapture.Resolution resolution = capture.resolve();
        DamageEventCapture.Observation observation = resolution.observation();
        if (observation != null) {
            if (observation.cancelled()) {
                application.finish(ApplicationOutcome.cancelled(
                        healthDelta, "Paper damage event was cancelled"));
            } else {
                Double adjusted = DamageEventCapture.safeEventAdjustedAmount(observation);
                application.finish(ApplicationOutcome.applied(adjusted, healthDelta));
            }
        } else if (resolution.match() == DamageEventCapture.Match.AMBIGUOUS) {
            // Never attribute an ambiguous event or claim the call was accepted.
            application.finish(ApplicationOutcome.failed(
                    "Paper damage event attribution was ambiguous; event outcome was not attributed",
                    healthDelta));
        } else if (healthDelta != null && healthDelta > 0.0) {
            application.finish(ApplicationOutcome.applied(null, healthDelta));
        } else {
            application.finish(ApplicationOutcome.cancelled(
                    healthDelta,
                    "Paper did not fire a damage event and no health loss was observed"
                            + " (invulnerability frame or other rejection)"));
        }
    }

    private static Double measureHealthDelta(Damageable damageable, double before) {
        try {
            double after = damageable.getHealth();
            if (!Double.isFinite(after) || after < 0.0) {
                return null;
            }
            double delta = before - after;
            return Double.isFinite(delta) ? delta : null;
        } catch (RuntimeException error) {
            return null;
        }
    }

    /**
     * Observes Paper damage events while a damage call has an active capture.
     * Only records events for the active target; correlation matching and
     * ambiguity handling are performed by {@link DamageEventCapture}. Never
     * mutates or cancels the event.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onEntityDamage(EntityDamageEvent event) {
        DamageEventCapture capture = activeCapture.get();
        if (capture == null) {
            return;
        }
        try {
            UUID targetId = event.getEntity().getUniqueId();
            UUID eventCorrelation = null;
            DamageSource source = event.getDamageSource();
            if (source != null && source.getDamageContext() != null) {
                eventCorrelation = source.getDamageContext()
                        .get(CORRELATION_POINTER)
                        .orElse(null);
            }
            capture.observe(
                    targetId, eventCorrelation, event.isCancelled(), event.getFinalDamage());
        } catch (RuntimeException ignored) {
            // Observation must never alter Paper damage handling.
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        for (PaperApplication application : new ArrayList<>(activeApplications)) {
            application.cancel();
        }
        activeApplications.clear();
        HandlerList.unregisterAll(this);
    }

    private static String message(Throwable error) {
        String text = error.getMessage();
        if (text == null || text.isBlank()) {
            return error.getClass().getSimpleName();
        }
        return text;
    }

    private final class PaperApplication {
        private final DamageRequest request;
        private final DamageCalculation calculation;
        private final Consumer<ApplicationOutcome> completion;
        private final UUID correlationId;
        private final Object stateLock = new Object();
        private boolean cancelled;
        private boolean finished;
        private boolean entityScheduled;
        private boolean damageDispatched;
        private volatile ScheduledTask globalTask;
        private volatile ScheduledTask entityTask;

        private PaperApplication(
                DamageRequest request,
                DamageCalculation calculation,
                Consumer<ApplicationOutcome> completion,
                UUID correlationId) {
            this.request = request;
            this.calculation = calculation;
            this.completion = completion;
            this.correlationId = correlationId;
        }

        private boolean isStopped() {
            synchronized (stateLock) {
                return cancelled || finished;
            }
        }

        private boolean beginEntitySchedule() {
            synchronized (stateLock) {
                if (cancelled || finished || entityScheduled) {
                    return false;
                }
                entityScheduled = true;
                return true;
            }
        }

        private boolean beginDamageDispatch() {
            synchronized (stateLock) {
                if (cancelled || finished || damageDispatched) {
                    return false;
                }
                damageDispatched = true;
                return true;
            }
        }

        private void setGlobalTask(ScheduledTask task) {
            globalTask = task;
            if (task != null && isStopped()) {
                cancelSafely(task);
            }
        }

        private void setEntityTask(ScheduledTask task) {
            entityTask = task;
            if (task != null && isStopped()) {
                cancelSafely(task);
            }
        }

        private void finish(ApplicationOutcome outcome) {
            synchronized (stateLock) {
                if (cancelled || finished) {
                    return;
                }
                finished = true;
            }
            activeApplications.remove(this);
            completion.accept(outcome);
        }

        private void cancel() {
            synchronized (stateLock) {
                if (cancelled || finished) {
                    return;
                }
                cancelled = true;
            }
            activeApplications.remove(this);
            cancelSafely(globalTask);
            cancelSafely(entityTask);
        }

        private static void cancelSafely(ScheduledTask task) {
            if (task != null) {
                try {
                    task.cancel();
                } catch (RuntimeException ignored) {
                    // Cancellation during shutdown must continue cleaning other tasks.
                }
            }
        }
    }
}
