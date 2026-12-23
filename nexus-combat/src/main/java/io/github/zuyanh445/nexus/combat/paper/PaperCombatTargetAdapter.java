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
import java.util.function.Consumer;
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
 *   <li>The global-region scheduler task (main thread on standard Paper)
 *       resolves the target UUID, checks entity validity and a
 *       {@link Damageable} target, then schedules an entity-scheduler task.</li>
 *   <li>The entity-scheduler task (the target's region thread, or the main
 *       thread on standard Paper) re-checks validity, reads health, calls
 *       {@link Damageable#damage(double, DamageSource)} with Paper's
 *       {@code minecraft:generic} damage type, reads health again and
 *       completes the outcome.</li>
 *   <li>The {@link EntityDamageEvent} monitor listener runs on the thread
 *       firing the event (the entity thread during the damage call) and only
 *       records the first event observed while a thread-local capture is
 *       active for the target UUID. If another listener triggers nested
 *       damage to the same entity during the dispatch, the observed event may
 *       be the nested event; this limitation is documented.</li>
 * </ul>
 *
 * <p>No blocking waits, sleeps or I/O run on a Paper scheduler thread. The
 * normal Paper damage path is used, so listeners may cancel or modify damage
 * and vanilla armor, potion effects and invulnerability still apply.</p>
 */
public final class PaperCombatTargetAdapter implements CombatTargetAdapter, Listener {

    private final Plugin plugin;
    private final Server server;
    private final Set<PaperApplication> activeApplications = ConcurrentHashMap.newKeySet();
    private final ThreadLocal<EventCapture> activeCapture = new ThreadLocal<>();
    private final AtomicBoolean closed = new AtomicBoolean();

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
        PaperApplication application = new PaperApplication(request, calculation, completion);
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
            damageSource = DamageSource.builder(org.bukkit.damage.DamageType.GENERIC).build();
        } catch (RuntimeException error) {
            application.finish(ApplicationOutcome.failed(
                    "Failed to create Paper damage source: " + message(error)));
            return;
        }
        EventCapture capture = new EventCapture(application.request.targetId());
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
        if (capture.observed) {
            if (capture.cancelled) {
                application.finish(ApplicationOutcome.cancelled(
                        healthDelta, "Paper damage event was cancelled"));
            } else {
                Double adjusted = Double.isFinite(capture.finalDamage) && capture.finalDamage >= 0.0
                        ? capture.finalDamage
                        : null;
                application.finish(ApplicationOutcome.applied(adjusted, healthDelta));
            }
        } else if (healthDelta != null && healthDelta > 0.0) {
            application.finish(ApplicationOutcome.applied(null, healthDelta));
        } else {
            application.finish(ApplicationOutcome.cancelled(
                    healthDelta, "Paper did not fire a damage event and no health loss was observed"));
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
     * Only records the first matching event for the target with the requested
     * original damage.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onEntityDamage(EntityDamageEvent event) {
        EventCapture capture = activeCapture.get();
        if (capture == null) {
            return;
        }
        if (!capture.targetId.equals(event.getEntity().getUniqueId())) {
            return;
        }
        capture.record(event);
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

    private static final class EventCapture {
        private final UUID targetId;
        private boolean observed;
        private boolean cancelled;
        private double finalDamage;

        private EventCapture(UUID targetId) {
            this.targetId = targetId;
        }

        private void record(EntityDamageEvent event) {
            if (observed) {
                return;
            }
            observed = true;
            cancelled = event.isCancelled();
            finalDamage = event.getFinalDamage();
        }
    }

    private final class PaperApplication {
        private final DamageRequest request;
        private final DamageCalculation calculation;
        private final Consumer<ApplicationOutcome> completion;
        private final AtomicBoolean completed = new AtomicBoolean();
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private volatile ScheduledTask globalTask;
        private volatile ScheduledTask entityTask;

        private PaperApplication(
                DamageRequest request,
                DamageCalculation calculation,
                Consumer<ApplicationOutcome> completion) {
            this.request = request;
            this.calculation = calculation;
            this.completion = completion;
        }

        private boolean isStopped() {
            return cancelled.get() || completed.get();
        }

        private void setGlobalTask(ScheduledTask task) {
            globalTask = task;
            if (task != null && cancelled.get()) {
                cancelSafely(task);
            }
        }

        private void setEntityTask(ScheduledTask task) {
            entityTask = task;
            if (task != null && cancelled.get()) {
                cancelSafely(task);
            }
        }

        private void finish(ApplicationOutcome outcome) {
            if (!completed.compareAndSet(false, true)) {
                return;
            }
            activeApplications.remove(this);
            if (cancelled.get()) {
                return;
            }
            completion.accept(outcome);
        }

        private void cancel() {
            cancelled.set(true);
            if (!completed.compareAndSet(false, true)) {
                return;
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
