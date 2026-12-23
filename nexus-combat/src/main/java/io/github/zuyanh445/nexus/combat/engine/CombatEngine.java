package io.github.zuyanh445.nexus.combat.engine;

import io.github.zuyanh445.nexus.api.EventBus;
import io.github.zuyanh445.nexus.api.NexusEvent;
import io.github.zuyanh445.nexus.api.combat.CombatApi;
import io.github.zuyanh445.nexus.api.combat.CombatRegistration;
import io.github.zuyanh445.nexus.api.combat.CriticalStrike;
import io.github.zuyanh445.nexus.api.combat.CriticalStrikeResult;
import io.github.zuyanh445.nexus.api.combat.DamageAppliedEvent;
import io.github.zuyanh445.nexus.api.combat.DamageCalculation;
import io.github.zuyanh445.nexus.api.combat.DamageCalculationEvent;
import io.github.zuyanh445.nexus.api.combat.DamageLimits;
import io.github.zuyanh445.nexus.api.combat.DamageMitigationMode;
import io.github.zuyanh445.nexus.api.combat.DamageModifier;
import io.github.zuyanh445.nexus.api.combat.DamagePreApplicationEvent;
import io.github.zuyanh445.nexus.api.combat.DamageProfile;
import io.github.zuyanh445.nexus.api.combat.DamageRequest;
import io.github.zuyanh445.nexus.api.combat.DamageResult;
import io.github.zuyanh445.nexus.api.combat.DamageTraceEntry;
import io.github.zuyanh445.nexus.api.combat.DamageType;
import io.github.zuyanh445.nexus.api.combat.PreApplicationDecision;
import io.github.zuyanh445.nexus.api.combat.PreApplicationInterceptor;
import io.github.zuyanh445.nexus.api.combat.ProfileReloadResult;
import io.github.zuyanh445.nexus.combat.application.ApplicationOutcome;
import io.github.zuyanh445.nexus.combat.application.CombatTargetAdapter;
import io.github.zuyanh445.nexus.combat.config.CombatProfileLoader;
import io.github.zuyanh445.nexus.combat.config.ProfileLoadOutcome;
import io.github.zuyanh445.nexus.combat.io.BoundedTaskExecutor;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Bounded, thread-safe implementation of {@link CombatApi}.
 *
 * <p>Calculation is pure and uses immutable snapshots read without holding
 * registry locks while external modifier evaluators run. Application
 * orchestration is Paper-free and delegates entity work to a
 * {@link CombatTargetAdapter} (the Paper adapter in production). Profile
 * parsing and file I/O run on a bounded background executor. Closing rejects
 * new registrations and calculations, cancels pending applications, closes
 * the adapter and executor and clears custom registrations.</p>
 */
public final class CombatEngine implements CombatApi, AutoCloseable {

    private static final Duration PROFILE_IO_CLOSE_TIMEOUT = Duration.ofSeconds(1);
    private static final int MAX_REASON_LENGTH = 500;

    private final EventBus events;
    private final Logger logger;
    private final CombatLimits limits;
    private final CombatTargetAdapter adapter;
    private final DamageTypeRegistry damageTypes;
    private final ModifierRegistry modifiers;
    private final ProfileStore profiles;
    private final CriticalRollSource criticalRolls;
    private final InterceptorRegistry interceptors;
    private final CombatProfileLoader profileLoader;
    private final BoundedTaskExecutor profileExecutor;
    private final Object stateLock = new Object();
    private final ThreadLocal<Boolean> evaluatingModifier = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private final ThreadLocal<Boolean> decidingPreApplication =
            ThreadLocal.withInitial(() -> Boolean.FALSE);
    private final Set<PendingApplication> pendingApplications = new LinkedHashSet<>();

    private volatile boolean started;
    private volatile boolean closed;
    private volatile Path profilesDirectory;

    public CombatEngine(
            EventBus events,
            Logger logger,
            CombatTargetAdapter adapter,
            CombatLimits limits) {
        this(events, logger, adapter, limits, new DeterministicCriticalRollSource());
    }

    /**
     * Creates an engine with an explicit critical-roll source. Intended for
     * deterministic tests; production uses the four-argument constructor.
     */
    public CombatEngine(
            EventBus events,
            Logger logger,
            CombatTargetAdapter adapter,
            CombatLimits limits,
            CriticalRollSource criticalRolls) {
        this.events = Objects.requireNonNull(events, "events");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.adapter = Objects.requireNonNull(adapter, "adapter");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.criticalRolls = Objects.requireNonNull(criticalRolls, "criticalRolls");
        this.interceptors = new InterceptorRegistry(limits.maxInterceptors());
        this.damageTypes = new DamageTypeRegistry(limits.maxDamageTypes());
        this.modifiers = new ModifierRegistry(limits.maxModifiers());
        this.profiles = new ProfileStore();
        this.profileLoader = new CombatProfileLoader(limits);
        this.profileExecutor = new BoundedTaskExecutor(
                "NexusCombat-Profiles", limits.maxQueuedProfileTasks());
    }

    /**
     * Starts the engine and begins the initial asynchronous profile load.
     *
     * @return future with the initial load outcome
     */
    public CompletableFuture<ProfileReloadResult> start(Path directory) {
        Objects.requireNonNull(directory, "directory");
        synchronized (stateLock) {
            if (closed) {
                throw new IllegalStateException("NexusCombat is disabled");
            }
            if (started) {
                throw new IllegalStateException("NexusCombat is already started");
            }
            profilesDirectory = directory.toAbsolutePath().normalize();
            started = true;
        }
        return loadProfiles();
    }

    @Override
    public DamageCalculation calculate(DamageRequest request) {
        Objects.requireNonNull(request, "request");
        if (closed) {
            return DamageCalculation.rejected(request.baseAmount(), "NexusCombat is disabled");
        }
        if (isRecursiveSubmissionBlocked()) {
            return DamageCalculation.rejected(
                    request.baseAmount(), "Recursive damage submission is not allowed");
        }
        DamageCalculation calculation = calculateInternal(request);
        publish(new DamageCalculationEvent(request, calculation));
        return calculation;
    }

    @Override
    public CompletableFuture<DamageResult> apply(DamageRequest request) {
        Objects.requireNonNull(request, "request");
        if (closed) {
            return CompletableFuture.failedFuture(new IllegalStateException("NexusCombat is disabled"));
        }
        if (isRecursiveSubmissionBlocked()) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("Recursive damage submission is not allowed"));
        }
        DamageCalculation calculation = calculateInternal(request);
        publish(new DamageCalculationEvent(request, calculation));
        if (!calculation.valid()) {
            DamageResult result = new DamageResult(
                    DamageResult.Status.INVALID, request, calculation, null, null, calculation.reason());
            publish(new DamageAppliedEvent(result));
            return CompletableFuture.completedFuture(result);
        }
        if (!request.mitigationMode().applicationSupported()) {
            String reason = request.mitigationMode()
                    + " mitigation is calculation-only and cannot be applied";
            DamageResult result = new DamageResult(
                    DamageResult.Status.INVALID, request, calculation, null, null, reason);
            publish(new DamageAppliedEvent(result));
            return CompletableFuture.completedFuture(result);
        }

        PreApplicationEvaluation evaluation = evaluatePreApplication(request, calculation);
        if (!evaluation.proceed()) {
            if (evaluation.disabled()) {
                return CompletableFuture.failedFuture(
                        new IllegalStateException("NexusCombat is disabled"));
            }
            DamageResult result = evaluation.result();
            publish(new DamageAppliedEvent(result));
            return CompletableFuture.completedFuture(result);
        }

        PendingApplication pending = new PendingApplication(request, calculation);
        boolean saturated = false;
        synchronized (stateLock) {
            if (closed) {
                return CompletableFuture.failedFuture(
                        new IllegalStateException("NexusCombat is disabled"));
            }
            if (pendingApplications.size() >= limits.maxPendingApplications()) {
                saturated = true;
            } else {
                pendingApplications.add(pending);
            }
        }
        if (saturated) {
            String reason = "Pending damage application limit reached (maximum "
                    + limits.maxPendingApplications() + ")";
            DamageResult result = new DamageResult(
                    DamageResult.Status.FAILED, request, calculation, null, null, reason);
            publish(new DamageAppliedEvent(result));
            return CompletableFuture.completedFuture(result);
        }

        CombatTargetAdapter.ApplyHandle handle;
        try {
            handle = adapter.apply(request, calculation, outcome -> completePending(pending, outcome));
        } catch (RuntimeException error) {
            completePending(pending, ApplicationOutcome.failed(
                    "Failed to schedule damage application: " + message(error)));
            return pending.future;
        }
        if (handle == null) {
            completePending(pending, ApplicationOutcome.failed(
                    "Damage adapter did not return a cancellation handle"));
        } else {
            pending.setHandle(handle);
        }
        return pending.future;
    }

    @Override
    public List<DamageType> damageTypes() {
        return damageTypes.snapshot();
    }

    @Override
    public Map<String, DamageProfile> profiles() {
        return profiles.snapshot();
    }

    @Override
    public Optional<DamageProfile> profile(String id) {
        return profiles.find(id);
    }

    @Override
    public CombatRegistration registerDamageType(DamageType type) {
        Objects.requireNonNull(type, "type");
        synchronized (stateLock) {
            if (closed) {
                throw new IllegalStateException("NexusCombat is disabled");
            }
            return damageTypes.register(type);
        }
    }

    @Override
    public CombatRegistration registerModifier(DamageModifier modifier) {
        Objects.requireNonNull(modifier, "modifier");
        synchronized (stateLock) {
            if (closed) {
                throw new IllegalStateException("NexusCombat is disabled");
            }
            if (modifier.scope() == DamageModifier.Scope.DAMAGE_TYPE
                    && !damageTypes.isSupported(new DamageType(modifier.scopeKey()))) {
                throw new IllegalArgumentException(
                        "Modifier references unregistered damage type: " + modifier.scopeKey());
            }
            return modifiers.register(modifier);
        }
    }

    @Override
    public CombatRegistration registerPreApplicationInterceptor(PreApplicationInterceptor interceptor) {
        Objects.requireNonNull(interceptor, "interceptor");
        synchronized (stateLock) {
            if (closed) {
                throw new IllegalStateException("NexusCombat is disabled");
            }
            return interceptors.register(interceptor);
        }
    }

    @Override
    public CompletableFuture<ProfileReloadResult> reloadProfiles() {
        if (closed) {
            return CompletableFuture.failedFuture(new IllegalStateException("NexusCombat is disabled"));
        }
        if (!started) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("NexusCombat has not started"));
        }
        return loadProfiles();
    }

    private CompletableFuture<ProfileReloadResult> loadProfiles() {
        Path directory = profilesDirectory;
        if (directory == null) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("NexusCombat has not started"));
        }
        return profileExecutor.submit("load combat profiles", () -> loadAndPublish(directory));
    }

    private ProfileReloadResult loadAndPublish(Path directory) {
        if (closed) {
            throw new IllegalStateException("NexusCombat is disabled");
        }
        Set<DamageType> supported = damageTypes.supportedSet();
        ProfileLoadOutcome outcome = profileLoader.loadDirectory(directory, supported);
        synchronized (stateLock) {
            if (closed) {
                throw new IllegalStateException("NexusCombat is disabled");
            }
            if (!outcome.success()) {
                List<String> errors = outcome.errors().isEmpty()
                        ? List.of("Unknown profile load failure")
                        : outcome.errors();
                return new ProfileReloadResult(false, profiles.size(), errors);
            }
            profiles.publish(outcome.profiles());
            return new ProfileReloadResult(true, profiles.size(), List.of());
        }
    }

    private DamageCalculation calculateInternal(DamageRequest request) {
        try {
            if (!damageTypes.isSupported(request.damageType())) {
                return DamageCalculation.rejected(request.baseAmount(),
                        "Unsupported damage type: " + request.damageType().id());
            }
            DamageProfile profile = profiles.find(request.profileId()).orElse(null);
            if (profile == null) {
                return DamageCalculation.rejected(request.baseAmount(),
                        "Unknown combat profile: " + request.profileId());
            }

            List<DamageModifier> snapshot = modifiers.snapshot();
            List<ResolvedModifier> resolved = new ArrayList<>();
            List<DamageTraceEntry> trace = new ArrayList<>();
            boolean bypassMitigation = request.damageType().isTrueDamage()
                    || request.mitigationMode() == DamageMitigationMode.BYPASS_CUSTOM_MITIGATION;
            for (DamageModifier modifier : snapshot) {
                if (!appliesTo(modifier, request)) {
                    continue;
                }
                if (modifier.operation() == DamageModifier.Operation.MITIGATION && bypassMitigation) {
                    continue;
                }
                double value;
                evaluatingModifier.set(Boolean.TRUE);
                try {
                    value = modifier.value().evaluate(request);
                } catch (RuntimeException error) {
                    return DamageCalculation.rejected(request.baseAmount(), boundedReason(
                            "Modifier '" + modifier.id() + "' failed: " + message(error)));
                } finally {
                    evaluatingModifier.set(Boolean.FALSE);
                }
                try {
                    DamageModifier.validateValue(modifier.operation(), value);
                } catch (IllegalArgumentException error) {
                    return DamageCalculation.rejected(request.baseAmount(), boundedReason(
                            "Modifier '" + modifier.id() + "' returned invalid value: "
                                    + message(error)));
                }
                resolved.add(new ResolvedModifier(modifier, value));
                trace.add(new DamageTraceEntry(
                        modifier.id(), modifier.priority(), modifier.operation(), modifier.scope(), value));
            }

            double additiveSum = 0.0;
            for (ResolvedModifier item : resolved) {
                if (item.modifier.operation() == DamageModifier.Operation.ADDITIVE) {
                    additiveSum += item.value;
                    if (!Double.isFinite(additiveSum)) {
                        throw new ArithmeticException("additive stage overflow");
                    }
                }
            }
            double afterAdditive = clamp(request.baseAmount() + additiveSum);

            double multiplicativeFactor = 1.0;
            for (ResolvedModifier item : resolved) {
                if (item.modifier.operation() == DamageModifier.Operation.MULTIPLICATIVE) {
                    multiplicativeFactor *= 1.0 + item.value / 100.0;
                    if (!Double.isFinite(multiplicativeFactor)) {
                        throw new ArithmeticException("multiplicative stage overflow");
                    }
                }
            }
            double afterMultiplicative = clamp(afterAdditive * multiplicativeFactor);

            // Critical stage: after multiplicative modifiers and before target mitigation/penetration/caps.
            CriticalStrike criticalConfig = request.critical() != null
                    ? request.critical()
                    : profile.critical();
            CriticalStrikeResult criticalResult;
            double afterCritical;
            if (criticalConfig.enabled()) {
                double roll;
                try {
                    roll = criticalRolls.roll(request);
                } catch (RuntimeException error) {
                    return DamageCalculation.rejected(request.baseAmount(), boundedReason(
                            "Critical roll failed: " + message(error)));
                }
                if (!Double.isFinite(roll) || roll < 0.0 || roll >= 1.0) {
                    return DamageCalculation.rejected(request.baseAmount(),
                            "Critical roll must be finite and in [0, 1)");
                }
                boolean criticalTriggered = roll < criticalConfig.chance();
                afterCritical = criticalTriggered
                        ? clamp(afterMultiplicative * criticalConfig.multiplier())
                        : afterMultiplicative;
                criticalResult = new CriticalStrikeResult(
                        true, criticalTriggered, criticalConfig.chance(),
                        criticalConfig.multiplier(), roll);
            } else {
                afterCritical = afterMultiplicative;
                criticalResult = new CriticalStrikeResult(
                        false, false, criticalConfig.chance(), criticalConfig.multiplier(), null);
            }

            double mitigationFactor = 1.0;
            for (ResolvedModifier item : resolved) {
                if (item.modifier.operation() == DamageModifier.Operation.MITIGATION) {
                    mitigationFactor *= 1.0 - item.value;
                    if (!Double.isFinite(mitigationFactor)) {
                        throw new ArithmeticException("mitigation stage overflow");
                    }
                }
            }

            double afterMitigation;
            double effectiveArmor = 0.0;
            double effectiveResistance = 0.0;
            if (request.damageType().isTrueDamage()) {
                // TRUE bypasses all Nexus mitigation and penetration consistently.
                afterMitigation = afterCritical;
            } else {
                afterMitigation = switch (request.mitigationMode()) {
                    case PAPER_VANILLA -> clamp(afterCritical * mitigationFactor);
                    case BYPASS_CUSTOM_MITIGATION -> afterCritical;
                    case NEXUS_CUSTOM -> {
                        double mitigated = clamp(afterCritical * mitigationFactor);
                        effectiveArmor = effectiveArmor(
                                profile.armor(), request.penetration().armorPenetration());
                        effectiveResistance = effectiveResistance(
                                profile.resistance(request.damageType()),
                                request.penetration().resistancePenetration());
                        double afterArmor = mitigated - effectiveArmor;
                        if (!Double.isFinite(afterArmor)) {
                            throw new ArithmeticException("non-finite armor mitigation result");
                        }
                        afterArmor = Math.max(0.0, afterArmor);
                        double afterResistance = afterArmor * (1.0 - effectiveResistance);
                        yield clamp(afterResistance);
                    }
                };
            }

            double lowerBound = profile.limits().minimumFor(request.damageType());
            double upperBound = profile.limits().capFor(request.damageType());
            double bounded = Math.min(Math.max(afterMitigation, lowerBound), upperBound);
            double finalAmount = clamp(bounded);
            return new DamageCalculation(
                    DamageCalculation.Status.CALCULATED,
                    request.baseAmount(),
                    afterAdditive,
                    afterMultiplicative,
                    afterCritical,
                    criticalResult,
                    effectiveArmor,
                    effectiveResistance,
                    afterMitigation,
                    finalAmount,
                    trace,
                    "");
        } catch (RuntimeException error) {
            return DamageCalculation.rejected(request.baseAmount(), boundedReason(
                    "Calculation failed: " + message(error)));
        }
    }

    private static boolean appliesTo(DamageModifier modifier, DamageRequest request) {
        return switch (modifier.scope()) {
            case GLOBAL -> true;
            case SOURCE -> {
                UUID key = UUID.fromString(modifier.scopeKey());
                yield key.equals(request.sourceActorId()) || key.equals(request.sourceEntityId());
            }
            case TARGET -> UUID.fromString(modifier.scopeKey()).equals(request.targetId());
            case DAMAGE_TYPE -> modifier.scopeKey().equals(request.damageType().id());
        };
    }

    private void completePending(PendingApplication pending, ApplicationOutcome outcome) {
        if (!pending.completed.compareAndSet(false, true)) {
            return;
        }
        ApplicationOutcome effective = outcome == null
                ? ApplicationOutcome.failed("Damage adapter returned no result")
                : outcome;
        synchronized (stateLock) {
            pendingApplications.remove(pending);
        }
        DamageResult result = new DamageResult(
                effective.status(),
                pending.request,
                pending.calculation,
                effective.eventAdjustedAmount(),
                effective.observedHealthDelta(),
                boundedReason(effective.reason()));
        publish(new DamageAppliedEvent(result));
        pending.future.complete(result);
    }

    /**
     * Disables the engine, cancels pending applications and closes resources.
     *
     * <p>Idempotent. Call from the Paper server thread during plugin disable.</p>
     */
    @Override
    public void close() {
        List<PendingApplication> toCancel;
        synchronized (stateLock) {
            if (closed) {
                return;
            }
            closed = true;
            toCancel = new ArrayList<>(pendingApplications);
            pendingApplications.clear();
        }
        for (PendingApplication pending : toCancel) {
            pending.cancelHandle();
        }
        try {
            adapter.close();
        } catch (RuntimeException error) {
            logger.log(Level.WARNING, "NexusCombat adapter close failed", error);
        }
        for (PendingApplication pending : toCancel) {
            completePending(pending, ApplicationOutcome.failed("NexusCombat is disabled"));
        }
        profileExecutor.close(PROFILE_IO_CLOSE_TIMEOUT);
        modifiers.clear();
        interceptors.clear();
        damageTypes.clearCustom();
        profiles.reset();
    }

    private PreApplicationEvaluation evaluatePreApplication(
            DamageRequest request, DamageCalculation calculation) {
        List<PreApplicationInterceptor> snapshot = interceptors.snapshot();
        if (snapshot.isEmpty()) {
            return PreApplicationEvaluation.continueFlow();
        }
        long start = System.nanoTime();
        long elapsedLimitNanos = TimeUnit.MILLISECONDS.toNanos(
                CombatApi.PRE_APPLICATION_DECISION_ELAPSED_LIMIT_MILLIS);
        DamagePreApplicationEvent event = new DamagePreApplicationEvent(request, calculation);
        decidingPreApplication.set(Boolean.TRUE);
        try {
            for (PreApplicationInterceptor interceptor : snapshot) {
                if (closed) {
                    return PreApplicationEvaluation.engineDisabled();
                }
                if (System.nanoTime() - start > elapsedLimitNanos) {
                    return PreApplicationEvaluation.terminated(failedResult(
                            request, calculation, elapsedLimitReason()));
                }
                PreApplicationDecision decision;
                try {
                    decision = interceptor.handler().inspect(event);
                } catch (RuntimeException error) {
                    return PreApplicationEvaluation.terminated(failedResult(request, calculation,
                            boundedReason("Pre-application interceptor '" + interceptor.id()
                                    + "' failed: " + message(error))));
                }
                if (decision == null) {
                    return PreApplicationEvaluation.terminated(failedResult(request, calculation,
                            "Pre-application interceptor '" + interceptor.id()
                                    + "' did not return a decision"));
                }
                if (System.nanoTime() - start > elapsedLimitNanos) {
                    return PreApplicationEvaluation.terminated(failedResult(
                            request, calculation, elapsedLimitReason()));
                }
                if (!decision.allowed()) {
                    return PreApplicationEvaluation.terminated(new DamageResult(
                            DamageResult.Status.VETOED, request, calculation, null, null,
                            boundedReason("Pre-application veto by '" + interceptor.id()
                                    + "': " + decision.reason())));
                }
            }
        } finally {
            decidingPreApplication.set(Boolean.FALSE);
        }
        if (closed) {
            return PreApplicationEvaluation.engineDisabled();
        }
        return PreApplicationEvaluation.continueFlow();
    }

    private static DamageResult failedResult(
            DamageRequest request, DamageCalculation calculation, String reason) {
        return new DamageResult(
                DamageResult.Status.FAILED, request, calculation, null, null, reason);
    }

    private static String elapsedLimitReason() {
        return "Pre-application decision exceeded the elapsed-time limit of "
                + CombatApi.PRE_APPLICATION_DECISION_ELAPSED_LIMIT_MILLIS + " ms";
    }

    private boolean isRecursiveSubmissionBlocked() {
        return Boolean.TRUE.equals(evaluatingModifier.get())
                || Boolean.TRUE.equals(decidingPreApplication.get());
    }

    private void publish(NexusEvent event) {
        try {
            events.publish(event);
        } catch (RuntimeException error) {
            logger.log(Level.WARNING,
                    "Failed to publish " + event.getClass().getSimpleName(), error);
        }
    }

    private static double clamp(double value) {
        if (!Double.isFinite(value)) {
            throw new ArithmeticException("non-finite damage amount");
        }
        if (value <= 0.0) {
            return 0.0;
        }
        return Math.min(value, DamageRequest.MAX_BASE_AMOUNT);
    }

    private static double effectiveArmor(double armor, double penetration) {
        double effective = Math.max(0.0, armor - penetration);
        if (!Double.isFinite(effective)) {
            throw new ArithmeticException("non-finite effective armor");
        }
        return Math.min(effective, DamageProfile.MAX_ARMOR);
    }

    private static double effectiveResistance(double resistance, double penetration) {
        double effective = Math.max(0.0, resistance - penetration);
        if (!Double.isFinite(effective)) {
            throw new ArithmeticException("non-finite effective resistance");
        }
        return Math.min(effective, 1.0);
    }

    private static String message(Throwable error) {
        Throwable cause = error;
        while ((cause instanceof CompletionException || cause instanceof ExecutionException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        String text = cause.getMessage();
        if (text == null || text.isBlank()) {
            return cause.getClass().getSimpleName();
        }
        return text;
    }

    private static String boundedReason(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String collapsed = text.replaceAll("\\s+", " ").trim();
        if (collapsed.length() > MAX_REASON_LENGTH) {
            return collapsed.substring(0, MAX_REASON_LENGTH - 3) + "...";
        }
        return collapsed;
    }

    private record ResolvedModifier(DamageModifier modifier, double value) {
    }

    private record PreApplicationEvaluation(boolean proceed, boolean disabled, DamageResult result) {

        private static PreApplicationEvaluation continueFlow() {
            return new PreApplicationEvaluation(true, false, null);
        }

        private static PreApplicationEvaluation engineDisabled() {
            return new PreApplicationEvaluation(false, true, null);
        }

        private static PreApplicationEvaluation terminated(DamageResult result) {
            return new PreApplicationEvaluation(false, false, result);
        }
    }

    private final class PendingApplication {
        private final DamageRequest request;
        private final DamageCalculation calculation;
        private final CompletableFuture<DamageResult> future = new CompletableFuture<>();
        private final AtomicBoolean completed = new AtomicBoolean();
        private volatile CombatTargetAdapter.ApplyHandle handle;

        private PendingApplication(DamageRequest request, DamageCalculation calculation) {
            this.request = request;
            this.calculation = calculation;
        }

        private void setHandle(CombatTargetAdapter.ApplyHandle handle) {
            this.handle = handle;
            if (completed.get()) {
                cancelHandle();
            }
        }

        private void cancelHandle() {
            CombatTargetAdapter.ApplyHandle current = handle;
            if (current != null) {
                try {
                    current.cancel();
                } catch (RuntimeException ignored) {
                    // Cleanup must continue even when one cancellation fails.
                }
            }
        }
    }
}
