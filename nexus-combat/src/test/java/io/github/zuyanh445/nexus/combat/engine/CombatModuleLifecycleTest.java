package io.github.zuyanh445.nexus.combat.engine;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.combat.CombatApi;
import io.github.zuyanh445.nexus.api.combat.DamageCalculation;
import io.github.zuyanh445.nexus.api.combat.DamageMitigationMode;
import io.github.zuyanh445.nexus.api.combat.DamageResult;
import io.github.zuyanh445.nexus.api.combat.DamageType;
import io.github.zuyanh445.nexus.api.combat.DamageRequest;
import io.github.zuyanh445.nexus.api.combat.ProfileReloadResult;
import io.github.zuyanh445.nexus.combat.application.ApplicationOutcome;
import io.github.zuyanh445.nexus.combat.support.FakeTargetAdapter;
import io.github.zuyanh445.nexus.combat.support.TestEventBus;
import io.github.zuyanh445.nexus.combat.support.TestNexusApi;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CombatModuleLifecycleTest {

    private static final UUID TARGET = UUID.fromString("00000000-0000-0000-0000-000000000401");

    @TempDir
    Path tempDir;

    @Test
    void startRegistersServiceLoadsProfilesAndCloseRemovesIt() throws Exception {
        Path profiles = tempDir.resolve("profiles");
        Files.createDirectories(profiles);
        Files.writeString(profiles.resolve("armored.yml"), """
                schema-version: 1
                id: nexus:armored_target
                armor: 20.0
                resistances:
                  fire: 0.15
                """);
        TestNexusApi api = new TestNexusApi();
        FakeTargetAdapter adapter = new FakeTargetAdapter();
        Logger logger = Logger.getAnonymousLogger();
        logger.setLevel(Level.OFF);
        CombatEngine engine = new CombatEngine(
                api.eventBus(), logger, adapter, CombatLimits.defaults());
        CombatModule module = new CombatModule(api, engine, profiles, logger);

        module.start();
        module.start();
        assertSame(engine, api.registry().require(CombatApi.SERVICE_KEY));
        assertTrue(api.registry().find(CombatApi.SERVICE_KEY).isPresent());

        // The reload queues behind the initial profile load on the single I/O worker.
        ProfileReloadResult reload = engine.reloadProfiles().get(5, SECONDS);
        assertTrue(reload.success(), () -> "errors: " + reload.errors());
        assertEquals(2, reload.profileCount());
        DamageCalculation calculation = engine.calculate(new DamageRequest(
                UUID.randomUUID(), null, null, null, TARGET, DamageType.FIRE, 100.0,
                "nexus:armored_target", java.util.Map.of(),
                DamageMitigationMode.NEXUS_CUSTOM));
        assertTrue(calculation.valid(), calculation::reason);
        // (100 - 20) * (1 - 0.15) = 68
        assertEquals(68.0, calculation.finalAmount(), 1.0e-9);

        CompletableFuture<DamageResult> pending = engine.apply(
                DamageRequest.simple(TARGET, DamageType.PHYSICAL, 10.0));
        assertFalse(pending.isDone());
        module.close();
        module.close();

        assertTrue(api.registry().find(CombatApi.SERVICE_KEY).isEmpty());
        assertEquals(1, api.registry().closedRegistrations());
        assertEquals(1, adapter.closeCount());
        assertEquals(1, adapter.cancelCount());
        DamageResult pendingResult = pending.get(1, SECONDS);
        assertEquals(DamageResult.Status.FAILED, pendingResult.status());
        assertTrue(pendingResult.reason().contains("disabled"));
        assertFalse(engine.calculate(
                DamageRequest.simple(TARGET, DamageType.PHYSICAL, 10.0)).valid());
    }

    @Test
    void closeWithoutStartStillClosesEngineAndIsIdempotent() {
        TestNexusApi api = new TestNexusApi();
        FakeTargetAdapter adapter = new FakeTargetAdapter();
        Logger logger = Logger.getAnonymousLogger();
        logger.setLevel(Level.OFF);
        CombatEngine engine = new CombatEngine(
                api.eventBus(), logger, adapter, CombatLimits.defaults());
        CombatModule module = new CombatModule(api, engine, tempDir.resolve("profiles"), logger);
        module.close();
        module.close();
        assertEquals(1, adapter.closeCount());
        assertEquals(0, api.registry().closedRegistrations());
        assertTrue(api.registry().find(CombatApi.SERVICE_KEY).isEmpty());
    }

    @Test
    void duplicateServiceRegistrationFailsStartWithoutLeakingRegistration() {
        TestNexusApi api = new TestNexusApi();
        FakeTargetAdapter adapter = new FakeTargetAdapter();
        Logger logger = Logger.getAnonymousLogger();
        logger.setLevel(Level.OFF);
        CombatEngine engine = new CombatEngine(
                api.eventBus(), logger, adapter, CombatLimits.defaults());
        api.registry().register(CombatApi.SERVICE_KEY, new CombatApi() {
            @Override
            public DamageCalculation calculate(DamageRequest request) {
                throw new UnsupportedOperationException();
            }

            @Override
            public CompletableFuture<DamageResult> apply(DamageRequest request) {
                throw new UnsupportedOperationException();
            }

            @Override
            public java.util.List<DamageType> damageTypes() {
                return java.util.List.of();
            }

            @Override
            public java.util.Optional<io.github.zuyanh445.nexus.api.combat.DamageProfile> profile(
                    String profileId) {
                return java.util.Optional.empty();
            }

            @Override
            public java.util.Map<String, io.github.zuyanh445.nexus.api.combat.DamageProfile> profiles() {
                return java.util.Map.of();
            }

            @Override
            public io.github.zuyanh445.nexus.api.combat.CombatRegistration registerDamageType(
                    DamageType type) {
                throw new UnsupportedOperationException();
            }

            @Override
            public io.github.zuyanh445.nexus.api.combat.CombatRegistration registerModifier(
                    io.github.zuyanh445.nexus.api.combat.DamageModifier modifier) {
                throw new UnsupportedOperationException();
            }

            @Override
            public io.github.zuyanh445.nexus.api.combat.CombatRegistration registerPreApplicationInterceptor(
                    io.github.zuyanh445.nexus.api.combat.PreApplicationInterceptor interceptor) {
                throw new UnsupportedOperationException();
            }

            @Override
            public CompletableFuture<ProfileReloadResult> reloadProfiles() {
                return CompletableFuture.completedFuture(
                        new ProfileReloadResult(true, 0, java.util.List.of()));
            }
        });
        CombatModule module = new CombatModule(api, engine, tempDir.resolve("profiles"), logger);
        assertThrows(IllegalStateException.class, module::start);
        assertEquals(0, api.registry().closedRegistrations());
        module.close();
        assertEquals(1, adapter.closeCount());
        // The pre-existing service belongs to the test, not to the failed module registration.
        assertTrue(api.registry().find(CombatApi.SERVICE_KEY).isPresent());
    }
}
