package io.github.zuyanh445.nexus.mobs.support;

import io.github.zuyanh445.nexus.api.combat.CombatApi;
import io.github.zuyanh445.nexus.api.combat.CombatRegistration;
import io.github.zuyanh445.nexus.api.combat.DamageCalculation;
import io.github.zuyanh445.nexus.api.combat.DamageModifier;
import io.github.zuyanh445.nexus.api.combat.DamageProfile;
import io.github.zuyanh445.nexus.api.combat.DamageRequest;
import io.github.zuyanh445.nexus.api.combat.DamageResult;
import io.github.zuyanh445.nexus.api.combat.DamageType;
import io.github.zuyanh445.nexus.api.combat.PreApplicationInterceptor;
import io.github.zuyanh445.nexus.api.combat.ProfileReloadResult;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** Minimal fake CombatApi recording applied damage requests. */
public final class FakeCombatApi implements CombatApi {

    private final List<DamageRequest> appliedRequests =
            Collections.synchronizedList(new ArrayList<>());
    public volatile boolean immediateExceptional;
    public volatile DamageResult.Status immediateStatus;
    public volatile RuntimeException applyThrow;

    public List<DamageRequest> appliedRequests() {
        synchronized (appliedRequests) {
            return List.copyOf(appliedRequests);
        }
    }

    @Override
    public DamageCalculation calculate(DamageRequest request) {
        return DamageCalculation.rejected(request.baseAmount(), "not used in tests");
    }

    @Override
    public CompletableFuture<DamageResult> apply(DamageRequest request) {
        appliedRequests.add(request);
        RuntimeException failure = applyThrow;
        if (failure != null) {
            throw failure;
        }
        if (immediateExceptional) {
            return CompletableFuture.failedFuture(new IllegalStateException("NexusCombat is disabled"));
        }
        DamageResult.Status status = immediateStatus;
        if (status != null) {
            return CompletableFuture.completedFuture(new DamageResult(
                    status,
                    request,
                    DamageCalculation.rejected(request.baseAmount(), "immediate test result"),
                    null,
                    null,
                    "immediate test result"));
        }
        return new CompletableFuture<>();
    }

    @Override
    public List<DamageType> damageTypes() {
        return DamageType.builtIns();
    }

    @Override
    public Map<String, DamageProfile> profiles() {
        return Map.of();
    }

    @Override
    public Optional<DamageProfile> profile(String id) {
        return Optional.empty();
    }

    @Override
    public CombatRegistration registerDamageType(DamageType type) {
        throw new UnsupportedOperationException("not used in tests");
    }

    @Override
    public CombatRegistration registerModifier(DamageModifier modifier) {
        throw new UnsupportedOperationException("not used in tests");
    }

    @Override
    public CombatRegistration registerPreApplicationInterceptor(
            PreApplicationInterceptor interceptor) {
        throw new UnsupportedOperationException("not used in tests");
    }

    @Override
    public CompletableFuture<ProfileReloadResult> reloadProfiles() {
        return CompletableFuture.failedFuture(new UnsupportedOperationException("not used in tests"));
    }
}
