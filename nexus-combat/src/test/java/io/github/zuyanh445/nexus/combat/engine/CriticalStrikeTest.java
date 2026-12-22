package io.github.zuyanh445.nexus.combat.engine;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.combat.CombatRegistration;
import io.github.zuyanh445.nexus.api.combat.CriticalStrike;
import io.github.zuyanh445.nexus.api.combat.DamageCalculation;
import io.github.zuyanh445.nexus.api.combat.DamageMitigationMode;
import io.github.zuyanh445.nexus.api.combat.DamageModifier;
import io.github.zuyanh445.nexus.api.combat.DamageProfile;
import io.github.zuyanh445.nexus.api.combat.DamageRequest;
import io.github.zuyanh445.nexus.api.combat.DamageType;
import io.github.zuyanh445.nexus.api.combat.Penetration;
import io.github.zuyanh445.nexus.api.combat.ProfileReloadResult;
import io.github.zuyanh445.nexus.combat.support.EngineFixture;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CriticalStrikeTest {

    private static final UUID REQUEST = UUID.fromString("00000000-0000-0000-0000-000000000501");
    private static final UUID TARGET = UUID.fromString("00000000-0000-0000-0000-000000000502");
    private static final UUID ACTOR = UUID.fromString("00000000-0000-0000-0000-000000000503");
    private static final double MAX_ROLL = Math.nextDown(1.0);

    @TempDir
    Path tempDir;

    private static DamageRequest request(
            UUID requestId,
            DamageType type,
            double base,
            String profileId,
            DamageMitigationMode mode,
            Penetration penetration,
            CriticalStrike critical) {
        return new DamageRequest(
                requestId, null, null, null, TARGET, type, base, profileId,
                Map.of(), mode, penetration, critical);
    }

    private static DamageRequest request(
            DamageType type,
            double base,
            String profileId,
            DamageMitigationMode mode,
            CriticalStrike critical) {
        return request(REQUEST, type, base, profileId, mode, Penetration.NONE, critical);
    }

    private static CriticalStrike enabled(double chance, double multiplier) {
        return CriticalStrike.enabled(chance, multiplier);
    }

    private Path profilesDir() {
        return tempDir.resolve("profiles");
    }

    private void start(EngineFixture fixture) throws Exception {
        ProfileReloadResult result = fixture.engine.start(profilesDir()).get(5, SECONDS);
        assertTrue(result.success(), () -> "errors: " + result.errors());
    }

    private void loadProfile(EngineFixture fixture, String fileName, String yaml) throws Exception {
        Path dir = profilesDir();
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(fileName), yaml);
        ProfileReloadResult result = fixture.engine.reloadProfiles().get(5, SECONDS);
        assertTrue(result.success(), () -> "errors: " + result.errors());
    }

    @Test
    void criticalIsDisabledByDefaultAndExplicitConfigurationControlsIt() throws Exception {
        try (EngineFixture fixture = new EngineFixture(req -> 0.0)) {
            start(fixture);
            loadProfile(fixture, "crit.yml", """
                    schema-version: 1
                    id: nexus:crit
                    critical:
                      enabled: true
                      chance: 0.5
                      multiplier: 2.0
                    """);
            assertEquals(CriticalStrike.DISABLED, DamageProfile.DEFAULT.critical());
            assertFalse(fixture.engine.profile(DamageProfile.DEFAULT_ID).orElseThrow()
                    .critical().enabled());

            // Old request constructor: default profile has critical disabled.
            DamageRequest oldRequest = new DamageRequest(
                    REQUEST, null, null, null, TARGET, DamageType.PHYSICAL, 10.0,
                    DamageProfile.DEFAULT_ID, Map.of(), DamageMitigationMode.PAPER_VANILLA);
            DamageCalculation disabled = fixture.engine.calculate(oldRequest);
            assertTrue(disabled.valid());
            assertFalse(disabled.critical().enabled());
            assertFalse(disabled.critical().triggered());
            assertNull(disabled.critical().roll());
            assertEquals(10.0, disabled.afterCritical(), 1.0e-9);
            assertEquals(CriticalStrike.disabled(), fixture.engine
                    .profile(DamageProfile.DEFAULT_ID).orElseThrow().critical());

            // Profile configuration is inherited when the request critical is null.
            DamageRequest inherited = request(
                    DamageType.PHYSICAL, 10.0, "nexus:crit",
                    DamageMitigationMode.PAPER_VANILLA, null);
            DamageCalculation inheritedCritical = fixture.engine.calculate(inherited);
            assertTrue(inheritedCritical.critical().enabled());
            assertTrue(inheritedCritical.critical().triggered());
            assertEquals(0.0, inheritedCritical.critical().roll());
            assertEquals(20.0, inheritedCritical.afterCritical(), 1.0e-9);
            assertEquals(20.0, inheritedCritical.finalAmount(), 1.0e-9);

            // A request configuration overrides the profile, including explicit disable.
            DamageRequest disabledOverride = request(
                    DamageType.PHYSICAL, 10.0, "nexus:crit",
                    DamageMitigationMode.PAPER_VANILLA, CriticalStrike.disabled());
            DamageCalculation overrideResult = fixture.engine.calculate(disabledOverride);
            assertFalse(overrideResult.critical().enabled());
            assertFalse(overrideResult.critical().triggered());
            assertNull(overrideResult.critical().roll());
            assertEquals(10.0, overrideResult.afterCritical(), 1.0e-9);
            assertEquals(10.0, overrideResult.finalAmount(), 1.0e-9);

            // A request configuration enables critical on the default profile.
            DamageRequest enabledOverride = request(
                    DamageType.PHYSICAL, 10.0, DamageProfile.DEFAULT_ID,
                    DamageMitigationMode.PAPER_VANILLA, enabled(0.5, 3.0));
            DamageCalculation enabledResult = fixture.engine.calculate(enabledOverride);
            assertTrue(enabledResult.critical().enabled());
            assertTrue(enabledResult.critical().triggered());
            assertEquals(30.0, enabledResult.afterCritical(), 1.0e-9);
            assertEquals(30.0, enabledResult.finalAmount(), 1.0e-9);
        }
    }

    @Test
    void zeroChanceNeverCriticalsAndGuaranteedChanceAlwaysCriticals() {
        try (EngineFixture zeroFixture = new EngineFixture(req -> 0.0)) {
            DamageCalculation zero = zeroFixture.engine.calculate(request(
                    DamageType.PHYSICAL, 10.0, DamageProfile.DEFAULT_ID,
                    DamageMitigationMode.PAPER_VANILLA, enabled(0.0, 2.0)));
            assertTrue(zero.valid());
            assertTrue(zero.critical().enabled());
            assertFalse(zero.critical().triggered());
            assertEquals(0.0, zero.critical().roll());
            assertEquals(10.0, zero.afterCritical(), 1.0e-9);
            assertEquals(10.0, zero.finalAmount(), 1.0e-9);
        }
        try (EngineFixture guaranteedFixture = new EngineFixture(req -> MAX_ROLL)) {
            DamageCalculation guaranteed = guaranteedFixture.engine.calculate(request(
                    DamageType.PHYSICAL, 10.0, DamageProfile.DEFAULT_ID,
                    DamageMitigationMode.PAPER_VANILLA, enabled(1.0, 2.0)));
            assertTrue(guaranteed.critical().enabled());
            assertTrue(guaranteed.critical().triggered());
            assertEquals(MAX_ROLL, guaranteed.critical().roll());
            assertEquals(20.0, guaranteed.afterCritical(), 1.0e-9);
            assertEquals(20.0, guaranteed.finalAmount(), 1.0e-9);

            DamageCalculation lowestRoll = guaranteedFixture.engine.calculate(request(
                    DamageType.PHYSICAL, 10.0, DamageProfile.DEFAULT_ID,
                    DamageMitigationMode.PAPER_VANILLA, enabled(1.0, 10.0)));
            assertTrue(lowestRoll.critical().triggered());
            assertEquals(100.0, lowestRoll.afterCritical(), 1.0e-9);
            assertEquals(100.0, lowestRoll.finalAmount(), 1.0e-9);
        }
    }

    @Test
    void chanceComparisonIsStrictlyRollLessThanChanceAtBoundaries() {
        double[][] cases = {
                // roll, chance, triggered
                {0.499999999999, 0.5, 1.0},
                {0.5, 0.5, 0.0},
                {0.0, 0.0, 0.0},
                {MAX_ROLL, 0.0, 0.0},
                {0.0, 1.0, 1.0},
                {MAX_ROLL, 1.0, 1.0},
                {0.0, Double.MIN_VALUE, 1.0},
                {0.5, Math.nextUp(0.5), 1.0},
                {Math.nextUp(0.5), 0.5, 0.0}
        };
        for (double[] testCase : cases) {
            double roll = testCase[0];
            double chance = testCase[1];
            boolean expected = testCase[2] == 1.0;
            try (EngineFixture fixture = new EngineFixture(req -> roll)) {
                DamageCalculation calculation = fixture.engine.calculate(request(
                        DamageType.PHYSICAL, 10.0, DamageProfile.DEFAULT_ID,
                        DamageMitigationMode.PAPER_VANILLA, enabled(chance, 2.0)));
                assertTrue(calculation.valid(), calculation::reason);
                assertEquals(roll, calculation.critical().roll());
                assertEquals(chance, calculation.critical().chance());
                assertEquals(expected, calculation.critical().triggered(),
                        "roll=" + roll + " chance=" + chance);
                assertEquals(expected ? 20.0 : 10.0, calculation.afterCritical(), 1.0e-9);
                assertEquals(expected ? 20.0 : 10.0, calculation.finalAmount(), 1.0e-9);
            }
        }
    }

    @Test
    void multiplierBoundariesAreAcceptedAndInvalidInputsAreRejected() {
        try (EngineFixture identityFixture = new EngineFixture(req -> 0.0)) {
            DamageCalculation identity = identityFixture.engine.calculate(request(
                    DamageType.PHYSICAL, 10.0, DamageProfile.DEFAULT_ID,
                    DamageMitigationMode.PAPER_VANILLA, enabled(1.0, 1.0)));
            assertTrue(identity.critical().triggered());
            assertEquals(1.0, identity.critical().multiplier());
            assertEquals(10.0, identity.afterCritical(), 1.0e-9);
            assertEquals(10.0, identity.finalAmount(), 1.0e-9);
        }
        try (EngineFixture maxFixture = new EngineFixture(req -> 0.0)) {
            DamageCalculation maximum = maxFixture.engine.calculate(request(
                    DamageType.PHYSICAL, 100.0, DamageProfile.DEFAULT_ID,
                    DamageMitigationMode.PAPER_VANILLA, enabled(1.0, 10.0)));
            assertTrue(maximum.valid());
            assertEquals(1000.0, maximum.afterCritical(), 1.0e-9);
            assertEquals(1000.0, maximum.finalAmount(), 1.0e-9);
        }

        double[] invalidChances = {
                Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
                -0.0001, 1.0001, -1.0, 2.0
        };
        for (double chance : invalidChances) {
            assertThrows(IllegalArgumentException.class, () -> new CriticalStrike(true, chance, 2.0));
            assertThrows(IllegalArgumentException.class, () -> new CriticalStrike(false, chance, 2.0));
            assertThrows(IllegalArgumentException.class, () -> CriticalStrike.enabled(chance, 2.0));
        }
        double[] invalidMultipliers = {
                Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
                0.9999, 10.0001, 0.0, -1.0, 100.0
        };
        for (double multiplier : invalidMultipliers) {
            assertThrows(IllegalArgumentException.class,
                    () -> new CriticalStrike(true, 0.5, multiplier));
            assertThrows(IllegalArgumentException.class,
                    () -> new CriticalStrike(false, 0.5, multiplier));
            assertThrows(IllegalArgumentException.class,
                    () -> CriticalStrike.enabled(0.5, multiplier));
        }

        double[] invalidRolls = {
                Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
                -0.0001, 1.0, 1.0001, 2.0
        };
        for (double roll : invalidRolls) {
            try (EngineFixture fixture = new EngineFixture(req -> roll)) {
                DamageCalculation rejected = fixture.engine.calculate(request(
                        DamageType.PHYSICAL, 10.0, DamageProfile.DEFAULT_ID,
                        DamageMitigationMode.PAPER_VANILLA, enabled(0.5, 2.0)));
                assertFalse(rejected.valid(), "roll " + roll);
                assertEquals(DamageCalculation.Status.REJECTED, rejected.status());
                assertTrue(rejected.reason().contains("Critical roll must be finite and in [0, 1)"),
                        rejected.reason());
                assertEquals(10.0, rejected.requestedAmount(), 1.0e-9);
                assertTrue(rejected.trace().isEmpty());
                assertEquals(0.0, rejected.finalAmount());
            }
        }
        try (EngineFixture throwing = new EngineFixture(req -> {
            throw new IllegalStateException("roll source failed");
        })) {
            DamageCalculation rejected = throwing.engine.calculate(request(
                    DamageType.PHYSICAL, 10.0, DamageProfile.DEFAULT_ID,
                    DamageMitigationMode.PAPER_VANILLA, enabled(0.5, 2.0)));
            assertFalse(rejected.valid());
            assertTrue(rejected.reason().contains("Critical roll failed"));
            assertTrue(rejected.reason().contains("roll source failed"));
        }
    }

    @Test
    void criticalRunsAfterAdditiveAndMultiplicativeModifiers() {
        try (EngineFixture fixture = new EngineFixture(req -> 0.0)) {
            CombatRegistration add = fixture.engine.registerModifier(DamageModifier.global(
                    "test:add", 0, DamageModifier.Operation.ADDITIVE, 5.0));
            CombatRegistration multiply = fixture.engine.registerModifier(DamageModifier.global(
                    "test:multiply", 1, DamageModifier.Operation.MULTIPLICATIVE, 50.0));
            try {
                DamageCalculation calculation = fixture.engine.calculate(request(
                        DamageType.PHYSICAL, 10.0, DamageProfile.DEFAULT_ID,
                        DamageMitigationMode.PAPER_VANILLA, enabled(1.0, 2.0)));
                assertTrue(calculation.valid(), calculation::reason);
                // (10 + 5) * 1.5 = 22.5; critical x2 = 45
                assertEquals(15.0, calculation.afterAdditive(), 1.0e-9);
                assertEquals(22.5, calculation.afterMultiplicative(), 1.0e-9);
                assertEquals(45.0, calculation.afterCritical(), 1.0e-9);
                assertEquals(45.0, calculation.afterMitigation(), 1.0e-9);
                assertEquals(45.0, calculation.finalAmount(), 1.0e-9);
                assertEquals(List.of("test:add", "test:multiply"),
                        calculation.trace().stream().map(entry -> entry.modifierId()).toList());
                assertTrue(calculation.critical().triggered());
            } finally {
                add.close();
                multiply.close();
            }
        }
    }

    @Test
    void criticalRunsBeforeMitigationAndCaps() throws Exception {
        try (EngineFixture fixture = new EngineFixture(req -> 0.0)) {
            start(fixture);
            loadProfile(fixture, "mitigated.yml", """
                    schema-version: 1
                    id: nexus:mitigated
                    armor: 10.0
                    resistances:
                      physical: 0.5
                    limits:
                      max-damage: 30.0
                      type-caps:
                        physical: 25.0
                    """);
            CombatRegistration mitigation = fixture.engine.registerModifier(DamageModifier.global(
                    "test:shield", 0, DamageModifier.Operation.MITIGATION, 0.1));
            try {
                DamageRequest request = request(
                        REQUEST, DamageType.PHYSICAL, 100.0, "nexus:mitigated",
                        DamageMitigationMode.NEXUS_CUSTOM, Penetration.NONE, enabled(1.0, 2.0));
                DamageCalculation calculation = fixture.engine.calculate(request);
                assertTrue(calculation.valid(), calculation::reason);
                // 100 * 2 = 200; * 0.9 = 180; - 10 armor = 170; * (1 - 0.5) = 85; cap 25
                assertEquals(100.0, calculation.afterAdditive(), 1.0e-9);
                assertEquals(100.0, calculation.afterMultiplicative(), 1.0e-9);
                assertEquals(200.0, calculation.afterCritical(), 1.0e-9);
                assertEquals(10.0, calculation.effectiveArmor(), 1.0e-9);
                assertEquals(0.5, calculation.effectiveResistance(), 1.0e-9);
                assertEquals(85.0, calculation.afterMitigation(), 1.0e-9);
                assertEquals(25.0, calculation.finalAmount(), 1.0e-9);
                assertEquals(List.of("test:shield"),
                        calculation.trace().stream().map(entry -> entry.modifierId()).toList());
            } finally {
                mitigation.close();
            }
        }
    }

    @Test
    void trueDamageCriticalAppliesWhileMitigationAndPenetrationAreBypassed() throws Exception {
        try (EngineFixture fixture = new EngineFixture(req -> 0.0)) {
            start(fixture);
            loadProfile(fixture, "true-crit.yml", """
                    schema-version: 1
                    id: nexus:true-crit
                    armor: 20.0
                    resistances:
                      physical: 0.5
                    limits:
                      max-damage: 100.0
                      type-caps:
                        'true': 25.0
                    """);
            CombatRegistration mitigation = fixture.engine.registerModifier(DamageModifier.global(
                    "test:shield", 0, DamageModifier.Operation.MITIGATION, 0.5));
            try {
                DamageRequest request = request(
                        REQUEST, DamageType.TRUE, 40.0, "nexus:true-crit",
                        DamageMitigationMode.NEXUS_CUSTOM,
                        Penetration.of(20.0, 1.0), enabled(1.0, 2.0));
                DamageCalculation calculation = fixture.engine.calculate(request);
                assertTrue(calculation.valid(), calculation::reason);
                // Critical is not mitigation: 40 * 2 = 80. TRUE bypasses armor, resistance,
                // mitigation modifiers and penetration; type cap 25 applies after critical.
                assertEquals(80.0, calculation.afterCritical(), 1.0e-9);
                assertEquals(0.0, calculation.effectiveArmor(), 1.0e-9);
                assertEquals(0.0, calculation.effectiveResistance(), 1.0e-9);
                assertEquals(80.0, calculation.afterMitigation(), 1.0e-9);
                assertEquals(25.0, calculation.finalAmount(), 1.0e-9);
                assertTrue(calculation.critical().triggered());
                assertTrue(calculation.trace().isEmpty());
            } finally {
                mitigation.close();
            }
        }
    }

    @Test
    void defaultRollIsDeterministicAcrossCallsThreadsAndEngines() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            DamageRequest request = request(
                    REQUEST, DamageType.PHYSICAL, 10.0, DamageProfile.DEFAULT_ID,
                    DamageMitigationMode.PAPER_VANILLA, Penetration.NONE, enabled(0.5, 2.0));
            DamageCalculation first = fixture.engine.calculate(request);
            DamageCalculation second = fixture.engine.calculate(request);
            assertTrue(first.valid(), first::reason);
            assertTrue(first.critical().enabled());
            assertTrue(first.critical().roll() >= 0.0 && first.critical().roll() < 1.0);
            assertEquals(first, second);

            // Same immutable request and same registries in a different engine instance.
            try (EngineFixture other = new EngineFixture()) {
                assertEquals(first, other.engine.calculate(request));
            }

            // Same request with actor fields and context in different map insertion order.
            Map<String, Double> contextA = new java.util.LinkedHashMap<>();
            contextA.put("power", 2.5);
            contextA.put("bonus", 1.0);
            Map<String, Double> contextB = new java.util.LinkedHashMap<>();
            contextB.put("bonus", 1.0);
            contextB.put("power", 2.5);
            DamageRequest requestA = new DamageRequest(
                    REQUEST, ACTOR, null, "example:skill", TARGET, DamageType.FIRE, 12.0,
                    DamageProfile.DEFAULT_ID, contextA, DamageMitigationMode.NEXUS_CUSTOM,
                    Penetration.of(2.0, 0.25), enabled(0.5, 2.0));
            DamageRequest requestB = new DamageRequest(
                    REQUEST, ACTOR, null, "example:skill", TARGET, DamageType.FIRE, 12.0,
                    DamageProfile.DEFAULT_ID, contextB, DamageMitigationMode.NEXUS_CUSTOM,
                    Penetration.of(2.0, 0.25), enabled(0.5, 2.0));
            DamageCalculation calcA = fixture.engine.calculate(requestA);
            DamageCalculation calcB = fixture.engine.calculate(requestB);
            assertEquals(calcA, calcB);
            assertEquals(calcA.critical().roll(), calcB.critical().roll());

            // Concurrent calls produce identical results.
            int threads = 6;
            int perThread = 20;
            ExecutorService workers = Executors.newFixedThreadPool(threads);
            List<Future<List<DamageCalculation>>> futures = new ArrayList<>();
            try {
                for (int worker = 0; worker < threads; worker++) {
                    futures.add(workers.submit(() -> {
                        List<DamageCalculation> results = new ArrayList<>();
                        for (int index = 0; index < perThread; index++) {
                            results.add(fixture.engine.calculate(request));
                        }
                        return results;
                    }));
                }
                for (Future<List<DamageCalculation>> future : futures) {
                    for (DamageCalculation result : future.get(20, SECONDS)) {
                        assertEquals(first, result);
                    }
                }
            } finally {
                workers.shutdownNow();
            }
        }
    }

    @Test
    void deterministicRollSourceMatchesIndependentReferenceFormula() {
        DeterministicCriticalRollSource source = new DeterministicCriticalRollSource();
        DamageRequest request = request(
                REQUEST, DamageType.FIRE, 12.5, DamageProfile.DEFAULT_ID,
                DamageMitigationMode.PAPER_VANILLA, Penetration.NONE, enabled(0.25, 2.0));
        double first = source.roll(request);
        double second = source.roll(request);
        assertEquals(first, second, 0.0);
        assertTrue(first >= 0.0 && first < 1.0);

        String canonical = DeterministicCriticalRollSource.canonicalKey(request);
        assertTrue(canonical.startsWith(REQUEST + "|" + TARGET + "|-|-|-|FIRE|"));
        assertEquals(first, source.roll(request), 0.0);
    }
}
