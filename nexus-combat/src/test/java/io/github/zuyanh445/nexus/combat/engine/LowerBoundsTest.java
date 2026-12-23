package io.github.zuyanh445.nexus.combat.engine;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.combat.CombatRegistration;
import io.github.zuyanh445.nexus.api.combat.CriticalStrike;
import io.github.zuyanh445.nexus.api.combat.DamageCalculation;
import io.github.zuyanh445.nexus.api.combat.DamageLimits;
import io.github.zuyanh445.nexus.api.combat.DamageMitigationMode;
import io.github.zuyanh445.nexus.api.combat.DamageModifier;
import io.github.zuyanh445.nexus.api.combat.DamagePreApplicationEvent;
import io.github.zuyanh445.nexus.api.combat.DamageProfile;
import io.github.zuyanh445.nexus.api.combat.DamageRequest;
import io.github.zuyanh445.nexus.api.combat.DamageResult;
import io.github.zuyanh445.nexus.api.combat.DamageType;
import io.github.zuyanh445.nexus.api.combat.Penetration;
import io.github.zuyanh445.nexus.api.combat.PreApplicationDecision;
import io.github.zuyanh445.nexus.api.combat.PreApplicationInterceptor;
import io.github.zuyanh445.nexus.api.combat.ProfileReloadResult;
import io.github.zuyanh445.nexus.combat.application.ApplicationOutcome;
import io.github.zuyanh445.nexus.combat.config.CombatProfileLoader;
import io.github.zuyanh445.nexus.combat.config.ProfileLoadOutcome;
import io.github.zuyanh445.nexus.combat.support.EngineFixture;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LowerBoundsTest {

    private static final UUID TARGET = UUID.fromString("00000000-0000-0000-0000-000000000a01");
    private static final String BOUNDS_PROFILE = """
            schema-version: 1
            id: nexus:bounds
            armor: 0.0
            limits:
              max-damage: 100.0
              min-damage: 10.0
              type-caps:
                fire: 50.0
              type-minimums:
                fire: 15.0
                'true': 30.0
            """;

    @TempDir
    Path tempDir;

    private final AtomicInteger caseIndex = new AtomicInteger();

    private static DamageRequest request(
            String profileId, DamageType type, double base, DamageMitigationMode mode) {
        return new DamageRequest(
                UUID.randomUUID(), null, null, null, TARGET, type, base,
                profileId, Map.of(), mode);
    }

    private static DamageRequest request(
            String profileId,
            DamageType type,
            double base,
            DamageMitigationMode mode,
            Penetration penetration,
            CriticalStrike critical) {
        return new DamageRequest(
                UUID.randomUUID(), null, null, null, TARGET, type, base,
                profileId, Map.of(), mode, penetration, critical);
    }

    private Path profilesDir() {
        return tempDir.resolve("profiles");
    }

    private void start(EngineFixture fixture) throws Exception {
        Files.createDirectories(profilesDir());
        ProfileReloadResult result = fixture.engine.start(profilesDir()).get(5, SECONDS);
        assertTrue(result.success(), () -> "errors: " + result.errors());
    }

    private void load(EngineFixture fixture, String yaml) throws Exception {
        Files.createDirectories(profilesDir());
        Files.writeString(profilesDir().resolve("bounds.yml"), yaml);
        ProfileReloadResult result = fixture.engine.reloadProfiles().get(5, SECONDS);
        assertTrue(result.success(), () -> "errors: " + result.errors());
    }

    private void assertLoaderRejects(String yaml, String... fragments) throws IOException {
        Path dir = tempDir.resolve("reject-" + caseIndex.incrementAndGet());
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("profile.yml"), yaml);
        Set<DamageType> supported = new LinkedHashSet<>(DamageType.builtIns());
        ProfileLoadOutcome outcome =
                new CombatProfileLoader(CombatLimits.defaults()).loadDirectory(dir, supported);
        assertFalse(outcome.success(), "expected rejection but got: " + outcome.profiles());
        assertNull(outcome.profiles());
        String joined = String.join("\n", outcome.errors());
        for (String fragment : fragments) {
            assertTrue(joined.contains(fragment),
                    () -> "expected '" + fragment + "' in errors:\n" + joined);
        }
    }

    @Test
    void defaultsAndLegacyConstructorKeepZeroLowerBound() {
        DamageLimits defaults = DamageLimits.defaults();
        assertEquals(0.0, defaults.minDamage());
        assertEquals(DamageLimits.DEFAULT_MIN_DAMAGE, defaults.minDamage());
        assertTrue(defaults.typeMinimums().isEmpty());
        assertEquals(0.0, defaults.minimumFor(DamageType.FIRE));

        DamageLimits legacy = new DamageLimits(100.0, Map.of(DamageType.FIRE, 20.0));
        assertEquals(0.0, legacy.minDamage());
        assertTrue(legacy.typeMinimums().isEmpty());
        assertEquals(100.0, legacy.capFor(DamageType.PHYSICAL));
        assertEquals(20.0, legacy.capFor(DamageType.FIRE));
        assertEquals(0.0, legacy.minimumFor(DamageType.FIRE));

        try (EngineFixture fixture = new EngineFixture()) {
            CombatRegistration negative = fixture.engine.registerModifier(DamageModifier.global(
                    "test:negative", 0, DamageModifier.Operation.ADDITIVE, -20.0));
            try {
                DamageCalculation calculation = fixture.engine.calculate(
                        request(DamageRequest.DEFAULT_PROFILE_ID, DamageType.PHYSICAL, 10.0,
                                DamageMitigationMode.PAPER_VANILLA));
                assertTrue(calculation.valid());
                assertEquals(0.0, calculation.afterMitigation(), 1.0e-9);
                assertEquals(0.0, calculation.finalAmount(), 1.0e-9);
            } finally {
                negative.close();
            }
            DamageCalculation plain = fixture.engine.calculate(
                    request(DamageRequest.DEFAULT_PROFILE_ID, DamageType.PHYSICAL, 5.0,
                            DamageMitigationMode.PAPER_VANILLA));
            assertEquals(5.0, plain.finalAmount(), 1.0e-9);
        }
    }

    @Test
    void missingLowerBoundFieldsInYamlPreserveCurrentUpperCapBehavior() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            start(fixture);
            load(fixture, """
                    schema-version: 1
                    id: nexus:legacy_limits
                    limits:
                      max-damage: 20.0
                      type-caps:
                        fire: 10.0
                    """);
            DamageProfile profile = fixture.engine.profile("nexus:legacy_limits").orElseThrow();
            assertEquals(0.0, profile.limits().minDamage());
            assertTrue(profile.limits().typeMinimums().isEmpty());
            assertEquals(20.0, profile.limits().capFor(DamageType.PHYSICAL));
            assertEquals(10.0, profile.limits().capFor(DamageType.FIRE));
            assertEquals(0.0, profile.limits().minimumFor(DamageType.FIRE));

            DamageCalculation small = fixture.engine.calculate(request(
                    "nexus:legacy_limits", DamageType.PHYSICAL, 5.0,
                    DamageMitigationMode.PAPER_VANILLA));
            assertEquals(5.0, small.finalAmount(), 1.0e-9);
            DamageCalculation capped = fixture.engine.calculate(request(
                    "nexus:legacy_limits", DamageType.FIRE, 100.0,
                    DamageMitigationMode.PAPER_VANILLA));
            assertEquals(10.0, capped.finalAmount(), 1.0e-9);
            DamageCalculation zero = fixture.engine.calculate(request(
                    "nexus:legacy_limits", DamageType.PHYSICAL, 0.0,
                    DamageMitigationMode.PAPER_VANILLA));
            assertEquals(0.0, zero.finalAmount(), 1.0e-9);
            assertEquals(DamageLimits.defaults(), new DamageLimits(
                    DamageLimits.MAX_CAP, Map.of(), 0.0, Map.of()));
        }
    }

    @Test
    void zeroLowerBoundKeepsZeroDamagePossible() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            start(fixture);
            load(fixture, """
                    schema-version: 1
                    id: nexus:zero_floor
                    limits:
                      min-damage: 0.0
                      max-damage: 0.0
                    """);
            DamageProfile profile = fixture.engine.profile("nexus:zero_floor").orElseThrow();
            assertEquals(0.0, profile.limits().minimumFor(DamageType.PHYSICAL));
            assertEquals(0.0, profile.limits().capFor(DamageType.PHYSICAL));
            DamageCalculation calculation = fixture.engine.calculate(request(
                    "nexus:zero_floor", DamageType.PHYSICAL, 50.0,
                    DamageMitigationMode.PAPER_VANILLA));
            assertTrue(calculation.valid());
            assertEquals(50.0, calculation.afterMitigation(), 1.0e-9);
            assertEquals(0.0, calculation.finalAmount(), 1.0e-9);
        }
    }

    @Test
    void positiveLowerBoundRaisesOnlyFinalAmountAfterMitigation() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            start(fixture);
            load(fixture, """
                    schema-version: 1
                    id: nexus:floor
                    limits:
                      min-damage: 20.0
                      max-damage: 100.0
                    """);
            DamageCalculation raised = fixture.engine.calculate(request(
                    "nexus:floor", DamageType.PHYSICAL, 5.0,
                    DamageMitigationMode.PAPER_VANILLA));
            assertTrue(raised.valid(), raised::reason);
            assertEquals(5.0, raised.afterAdditive(), 1.0e-9);
            assertEquals(5.0, raised.afterMultiplicative(), 1.0e-9);
            assertEquals(5.0, raised.afterCritical(), 1.0e-9);
            assertEquals(5.0, raised.afterMitigation(), 1.0e-9);
            assertEquals(20.0, raised.finalAmount(), 1.0e-9,
                    "lower bound applies after mitigation and only changes the bounds stage");

            DamageCalculation zeroToFloor = fixture.engine.calculate(request(
                    "nexus:floor", DamageType.PHYSICAL, 0.0,
                    DamageMitigationMode.PAPER_VANILLA));
            assertEquals(20.0, zeroToFloor.finalAmount(), 1.0e-9);

            DamageCalculation aboveFloor = fixture.engine.calculate(request(
                    "nexus:floor", DamageType.PHYSICAL, 50.0,
                    DamageMitigationMode.PAPER_VANILLA));
            assertEquals(50.0, aboveFloor.finalAmount(), 1.0e-9);
        }
    }

    @Test
    void perTypeMinimumsAndCapsCombineDeterministicallyAcrossModes() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            start(fixture);
            load(fixture, BOUNDS_PROFILE);
            DamageProfile profile = fixture.engine.profile("nexus:bounds").orElseThrow();
            assertEquals(10.0, profile.limits().minimumFor(DamageType.PHYSICAL));
            assertEquals(15.0, profile.limits().minimumFor(DamageType.FIRE));
            assertEquals(10.0, profile.limits().minimumFor(DamageType.ICE));
            assertEquals(30.0, profile.limits().minimumFor(DamageType.TRUE));
            assertEquals(100.0, profile.limits().capFor(DamageType.PHYSICAL));
            assertEquals(50.0, profile.limits().capFor(DamageType.FIRE));
            assertEquals(100.0, profile.limits().capFor(DamageType.TRUE));
            assertThrows(UnsupportedOperationException.class,
                    () -> profile.limits().typeMinimums().put(DamageType.ICE, 1.0));

            assertEquals(10.0, fixture.engine.calculate(request(
                    "nexus:bounds", DamageType.PHYSICAL, 2.0,
                    DamageMitigationMode.PAPER_VANILLA)).finalAmount(), 1.0e-9);
            assertEquals(15.0, fixture.engine.calculate(request(
                    "nexus:bounds", DamageType.FIRE, 5.0,
                    DamageMitigationMode.PAPER_VANILLA)).finalAmount(), 1.0e-9);
            assertEquals(50.0, fixture.engine.calculate(request(
                    "nexus:bounds", DamageType.FIRE, 100.0,
                    DamageMitigationMode.PAPER_VANILLA)).finalAmount(), 1.0e-9);
            assertEquals(10.0, fixture.engine.calculate(request(
                    "nexus:bounds", DamageType.ICE, 3.0,
                    DamageMitigationMode.PAPER_VANILLA)).finalAmount(), 1.0e-9);
            assertEquals(30.0, fixture.engine.calculate(request(
                    "nexus:bounds", DamageType.TRUE, 2.0,
                    DamageMitigationMode.PAPER_VANILLA)).finalAmount(), 1.0e-9);
            assertEquals(100.0, fixture.engine.calculate(request(
                    "nexus:bounds", DamageType.TRUE, 200.0,
                    DamageMitigationMode.PAPER_VANILLA)).finalAmount(), 1.0e-9);

            assertEquals(10.0, fixture.engine.calculate(request(
                    "nexus:bounds", DamageType.PHYSICAL, 2.0,
                    DamageMitigationMode.BYPASS_CUSTOM_MITIGATION)).finalAmount(), 1.0e-9);
            assertEquals(10.0, fixture.engine.calculate(request(
                    "nexus:bounds", DamageType.PHYSICAL, 2.0,
                    DamageMitigationMode.NEXUS_CUSTOM)).finalAmount(), 1.0e-9);
        }
    }

    @Test
    void lowerBoundEqualOrGreaterThanUpperCapIsValidatedOrRejected() {
        DamageLimits equal = new DamageLimits(
                25.0, Map.of(DamageType.FIRE, 25.0), 25.0, Map.of(DamageType.FIRE, 25.0));
        assertEquals(25.0, equal.minimumFor(DamageType.PHYSICAL));
        assertEquals(25.0, equal.minimumFor(DamageType.FIRE));
        assertEquals(25.0, equal.capFor(DamageType.PHYSICAL));
        assertEquals(25.0, equal.capFor(DamageType.FIRE));

        assertThrows(IllegalArgumentException.class,
                () -> new DamageLimits(25.0, Map.of(), 25.1, Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageLimits(100.0, Map.of(DamageType.FIRE, 20.0), 0.0,
                        Map.of(DamageType.FIRE, 21.0)));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageLimits(100.0, Map.of(DamageType.FIRE, 20.0), 30.0, Map.of()));
    }

    @Test
    void rejectsInvalidLowerBoundContracts() {
        assertThrows(IllegalArgumentException.class,
                () -> new DamageLimits(100.0, Map.of(), -0.1, Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageLimits(100.0, Map.of(), Double.NaN, Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageLimits(100.0, Map.of(), Double.POSITIVE_INFINITY, Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageLimits(100.0, Map.of(), Double.NEGATIVE_INFINITY, Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageLimits(100.0, Map.of(), DamageLimits.MAX_CAP + 1.0, Map.of()));
        assertThrows(NullPointerException.class,
                () -> new DamageLimits(100.0, Map.of(), 0.0, null));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageLimits(100.0, Map.of(), 0.0,
                        Map.of(DamageType.FIRE, -1.0)));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageLimits(100.0, Map.of(), 0.0,
                        Map.of(DamageType.FIRE, Double.NaN)));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageLimits(100.0, Map.of(), 0.0,
                        Map.of(DamageType.FIRE, Double.POSITIVE_INFINITY)));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageLimits(100.0, Map.of(), 0.0,
                        Map.of(DamageType.FIRE, DamageLimits.MAX_CAP + 1.0)));
        Map<DamageType, Double> withNullValue = new java.util.HashMap<>();
        withNullValue.put(DamageType.FIRE, null);
        assertThrows(IllegalArgumentException.class,
                () -> new DamageLimits(100.0, Map.of(), 0.0, withNullValue));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageLimits(100.0, Map.of(), 100.1, Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageLimits(100.0, Map.of(), 0.0,
                        Map.of(DamageType.FIRE, 101.0)));
    }

    @Test
    void lowerBoundInteractsWithCriticalPenetrationMitigationAndUpperCap() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            start(fixture);
            load(fixture, """
                    schema-version: 1
                    id: nexus:layered
                    armor: 20.0
                    resistances:
                      fire: 0.5
                    critical:
                      enabled: true
                      chance: 1.0
                      multiplier: 2.0
                    limits:
                      min-damage: 100.0
                      max-damage: 120.0
                    """);

            DamageCalculation floored = fixture.engine.calculate(request(
                    "nexus:layered", DamageType.FIRE, 100.0,
                    DamageMitigationMode.NEXUS_CUSTOM));
            assertTrue(floored.valid(), floored::reason);
            assertEquals(200.0, floored.afterCritical(), 1.0e-9);
            assertEquals(20.0, floored.effectiveArmor(), 1.0e-9);
            assertEquals(0.5, floored.effectiveResistance(), 1.0e-9);
            assertEquals(90.0, floored.afterMitigation(), 1.0e-9);
            assertEquals(100.0, floored.finalAmount(), 1.0e-9,
                    "mitigation runs first, then lower bound raises 90 to 100");

            DamageCalculation capped = fixture.engine.calculate(request(
                    "nexus:layered", DamageType.FIRE, 100.0,
                    DamageMitigationMode.NEXUS_CUSTOM, Penetration.of(10.0, 0.2),
                    null));
            assertTrue(capped.valid(), capped::reason);
            assertEquals(200.0, capped.afterCritical(), 1.0e-9);
            assertEquals(10.0, capped.effectiveArmor(), 1.0e-9);
            assertEquals(0.3, capped.effectiveResistance(), 1.0e-9);
            assertEquals(133.0, capped.afterMitigation(), 1.0e-9);
            assertEquals(120.0, capped.finalAmount(), 1.0e-9,
                    "penetration lowers mitigation, then upper cap wins over lower bound");

            DamageCalculation criticalDisabled = fixture.engine.calculate(request(
                    "nexus:layered", DamageType.FIRE, 100.0,
                    DamageMitigationMode.NEXUS_CUSTOM, Penetration.of(10.0, 0.2),
                    CriticalStrike.DISABLED));
            assertTrue(criticalDisabled.valid(), criticalDisabled::reason);
            assertEquals(100.0, criticalDisabled.afterCritical(), 1.0e-9);
            assertEquals(63.0, criticalDisabled.afterMitigation(), 1.0e-9);
            assertEquals(100.0, criticalDisabled.finalAmount(), 1.0e-9);
        }
    }

    @Test
    void lowerBoundDoesNotBypassVetoCancellationOrTargetUnavailability() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            start(fixture);
            load(fixture, """
                    schema-version: 1
                    id: nexus:floor_only
                    limits:
                      min-damage: 20.0
                    """);
            DamageRequest request = request(
                    "nexus:floor_only", DamageType.PHYSICAL, 5.0,
                    DamageMitigationMode.PAPER_VANILLA);
            assertEquals(20.0, fixture.engine.calculate(request).finalAmount(), 1.0e-9);

            CombatRegistration veto = fixture.engine.registerPreApplicationInterceptor(
                    new PreApplicationInterceptor("test:veto", 0,
                            event -> PreApplicationDecision.veto("blocked with lower bound")));
            try {
                DamageResult vetoed = fixture.engine.apply(request).get(1, SECONDS);
                assertEquals(DamageResult.Status.VETOED, vetoed.status());
                assertEquals(20.0, vetoed.calculation().finalAmount(), 1.0e-9);
                assertEquals(0, fixture.adapter.calls().size());
            } finally {
                veto.close();
            }

            CompletableFuture<DamageResult> cancelledFuture = fixture.engine.apply(request);
            assertEquals(1, fixture.adapter.calls().size());
            fixture.adapter.completeLast(
                    ApplicationOutcome.cancelled(0.0, "Paper damage event was cancelled"));
            DamageResult cancelled = cancelledFuture.get(1, SECONDS);
            assertEquals(DamageResult.Status.CANCELLED, cancelled.status());
            assertEquals(20.0, cancelled.calculation().finalAmount(), 1.0e-9);

            CompletableFuture<DamageResult> unavailableFuture = fixture.engine.apply(request);
            fixture.adapter.completeLast(
                    ApplicationOutcome.targetUnavailable("Target entity is not available"));
            DamageResult unavailable = unavailableFuture.get(1, SECONDS);
            assertEquals(DamageResult.Status.TARGET_UNAVAILABLE, unavailable.status());
            assertEquals(20.0, unavailable.calculation().finalAmount(), 1.0e-9);
        }
    }

    @Test
    void loaderRejectsInvalidLowerBoundConfiguration() throws IOException {
        assertLoaderRejects("""
                schema-version: 1
                id: nexus:bad
                limits:
                  min-damage: -1.0
                """, "limits.min-damage", "between 0 and");
        assertLoaderRejects("""
                schema-version: 1
                id: nexus:bad
                limits:
                  min-damage: .nan
                """, "limits.min-damage", "must be finite");
        assertLoaderRejects("""
                schema-version: 1
                id: nexus:bad
                limits:
                  min-damage: .inf
                """, "limits.min-damage", "must be finite");
        assertLoaderRejects("""
                schema-version: 1
                id: nexus:bad
                limits:
                  min-damage: 1000000.1
                """, "limits.min-damage", "between 0 and");
        assertLoaderRejects("""
                schema-version: 1
                id: nexus:bad
                limits:
                  min-damage: low
                """, "limits.min-damage", "must be a number");
        assertLoaderRejects("""
                schema-version: 1
                id: nexus:bad
                limits:
                  type-minimums: []
                """, "limits.type-minimums", "must be a mapping");
        assertLoaderRejects("""
                schema-version: 1
                id: nexus:bad
                limits:
                  type-minimums:
                    fire: low
                """, "limits.type-minimums.fire", "must be a number");
        assertLoaderRejects("""
                schema-version: 1
                id: nexus:bad
                limits:
                  type-minimums:
                    fire: -0.1
                """, "limits.type-minimums.fire", "between 0 and");
        assertLoaderRejects("""
                schema-version: 1
                id: nexus:bad
                limits:
                  type-minimums:
                    fire: .inf
                """, "limits.type-minimums.fire", "between 0 and");
        assertLoaderRejects("""
                schema-version: 1
                id: nexus:bad
                limits:
                  type-minimums:
                    void: 5.0
                """, "limits.type-minimums.void", "unsupported damage type");
        assertLoaderRejects("""
                schema-version: 1
                id: nexus:bad
                limits:
                  max-damage: 100.0
                  min-damage: 200.0
                """, "limits", "minDamage", "maxDamage");
        assertLoaderRejects("""
                schema-version: 1
                id: nexus:bad
                limits:
                  type-caps:
                    fire: 20.0
                  type-minimums:
                    fire: 25.0
                """, "limits", "effective lower bound", "effective cap");
        assertLoaderRejects("""
                schema-version: 1
                id: nexus:bad
                limits:
                  min-damage: 30.0
                  type-caps:
                    fire: 20.0
                """, "limits", "effective lower bound", "effective cap");
    }

    @Test
    void acceptsValidLowerBoundConfigurationIncludingTrueAndCustomTypes() throws IOException {
        Path dir = tempDir.resolve("profiles-valid");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("bounds.yml"), BOUNDS_PROFILE);
        Set<DamageType> supported = new LinkedHashSet<>(DamageType.builtIns());
        ProfileLoadOutcome outcome =
                new CombatProfileLoader(CombatLimits.defaults()).loadDirectory(dir, supported);
        assertTrue(outcome.success(), () -> "errors: " + outcome.errors());
        DamageLimits limits = outcome.profiles().get("nexus:bounds").limits();
        assertEquals(10.0, limits.minDamage());
        assertEquals(15.0, limits.minimumFor(DamageType.FIRE));
        assertEquals(30.0, limits.minimumFor(DamageType.TRUE));
        assertEquals(50.0, limits.capFor(DamageType.FIRE));
    }

    @Test
    void invalidLowerBoundReloadKeepsLastKnownGoodSnapshot() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            start(fixture);
            Path file = profilesDir().resolve("bounds.yml");
            Files.writeString(file, """
                    schema-version: 1
                    id: nexus:reload_bounds
                    limits:
                      min-damage: 10.0
                      max-damage: 100.0
                    """);
            assertTrue(fixture.engine.reloadProfiles().get(5, SECONDS).success());
            DamageRequest request = request(
                    "nexus:reload_bounds", DamageType.PHYSICAL, 2.0,
                    DamageMitigationMode.PAPER_VANILLA);
            assertEquals(10.0, fixture.engine.calculate(request).finalAmount(), 1.0e-9);
            Map<String, DamageProfile> before = fixture.engine.profiles();
            DamageProfile profileBefore =
                    fixture.engine.profile("nexus:reload_bounds").orElseThrow();

            Files.writeString(file, """
                    schema-version: 1
                    id: nexus:reload_bounds
                    limits:
                      min-damage: 200.0
                      max-damage: 100.0
                    """);
            ProfileReloadResult globalConflict = fixture.engine.reloadProfiles().get(5, SECONDS);
            assertFalse(globalConflict.success());
            assertTrue(String.join("\n", globalConflict.errors())
                    .contains("minDamage"), String.join("\n", globalConflict.errors()));
            assertSame(before, fixture.engine.profiles());
            assertEquals(profileBefore,
                    fixture.engine.profile("nexus:reload_bounds").orElseThrow());
            assertEquals(10.0, fixture.engine.calculate(request).finalAmount(), 1.0e-9);

            Files.writeString(file, """
                    schema-version: 1
                    id: nexus:reload_bounds
                    limits:
                      type-caps:
                        fire: 20.0
                      type-minimums:
                        fire: 25.0
                    """);
            ProfileReloadResult typeConflict = fixture.engine.reloadProfiles().get(5, SECONDS);
            assertFalse(typeConflict.success());
            assertTrue(String.join("\n", typeConflict.errors())
                    .contains("effective lower bound"), String.join("\n", typeConflict.errors()));
            assertSame(before, fixture.engine.profiles());
            assertEquals(10.0, fixture.engine.calculate(request).finalAmount(), 1.0e-9);

            Files.writeString(file, """
                    schema-version: 1
                    id: nexus:reload_bounds
                    limits:
                      min-damage: 0.0
                      max-damage: 100.0
                    """);
            ProfileReloadResult recovered = fixture.engine.reloadProfiles().get(5, SECONDS);
            assertTrue(recovered.success(), () -> "errors: " + recovered.errors());
            assertEquals(2.0, fixture.engine.calculate(request).finalAmount(), 1.0e-9);
        }
    }
}
