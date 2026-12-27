package io.github.zuyanh445.nexus.combat.engine;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PenetrationCalculationTest {

    private static final UUID REQUEST = UUID.fromString("00000000-0000-0000-0000-000000000601");
    private static final UUID TARGET = UUID.fromString("00000000-0000-0000-0000-000000000602");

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
            Penetration penetration) {
        return request(REQUEST, type, base, profileId, mode, penetration, null);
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

    private static void assertAmounts(
            DamageCalculation calculation,
            double afterCritical,
            double afterMitigation,
            double finalAmount) {
        assertEquals(afterCritical, calculation.afterCritical(), 1.0e-9);
        assertEquals(afterMitigation, calculation.afterMitigation(), 1.0e-9);
        assertEquals(finalAmount, calculation.finalAmount(), 1.0e-9);
    }

    @Test
    void noPenetrationPreservesTheExistingMitigationFormula() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            start(fixture);
            loadProfile(fixture, "armored.yml", """
                    schema-version: 1
                    id: nexus:armored
                    armor: 20.0
                    resistances:
                      fire: 0.25
                    """);
            CombatRegistration mitigation = fixture.engine.registerModifier(DamageModifier.global(
                    "test:shield", 0, DamageModifier.Operation.MITIGATION, 0.1));
            try {
                // Legacy request constructor: penetration NONE, critical inherited (disabled).
                DamageRequest request = new DamageRequest(
                        REQUEST, null, null, null, TARGET, DamageType.FIRE, 100.0,
                        "nexus:armored", Map.of(), DamageMitigationMode.NEXUS_CUSTOM);
                assertEquals(Penetration.NONE, request.penetration());
                DamageCalculation calculation = fixture.engine.calculate(request);
                assertTrue(calculation.valid(), calculation::reason);
                // 100 * (1 - 0.1) = 90; - 20 = 70; * (1 - 0.25) = 52.5
                assertEquals(20.0, calculation.effectiveArmor(), 1.0e-9);
                assertEquals(0.25, calculation.effectiveResistance(), 1.0e-9);
                assertAmounts(calculation, 100.0, 52.5, 52.5);
                assertFalse(calculation.critical().enabled());
                assertEquals(0.0, fixture.engine.profile("nexus:armored").orElseThrow()
                        .critical().chance());
            } finally {
                mitigation.close();
            }
        }
    }

    @Test
    void partialPenetrationReducesArmorAndResistanceBeforeTheyApply() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            start(fixture);
            loadProfile(fixture, "armored.yml", """
                    schema-version: 1
                    id: nexus:armored
                    armor: 20.0
                    resistances:
                      fire: 0.5
                    """);
            DamageCalculation calculation = fixture.engine.calculate(request(
                    DamageType.FIRE, 100.0, "nexus:armored",
                    DamageMitigationMode.NEXUS_CUSTOM, Penetration.of(8.0, 0.2)));
            assertTrue(calculation.valid(), calculation::reason);
            // Effective armor 20 - 8 = 12; effective resistance 0.5 - 0.2 = 0.3.
            // (100 - 12) * (1 - 0.3) = 61.6
            assertEquals(12.0, calculation.effectiveArmor(), 1.0e-9);
            assertEquals(0.3, calculation.effectiveResistance(), 1.0e-9);
            assertAmounts(calculation, 100.0, 61.6, 61.6);

            DamageCalculation physical = fixture.engine.calculate(request(
                    DamageType.PHYSICAL, 50.0, "nexus:armored",
                    DamageMitigationMode.NEXUS_CUSTOM, Penetration.of(0.0, 0.2)));
            // No armor penetration: armor stays 20. No physical resistance configured:
            // resistance is 0 and stays 0 after penetration.
            assertEquals(20.0, physical.effectiveArmor(), 1.0e-9);
            assertEquals(0.0, physical.effectiveResistance(), 1.0e-9);
            assertAmounts(physical, 50.0, 30.0, 30.0);
        }
    }

    @Test
    void fullExcessAndMaximumPenetrationClampAtZero() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            start(fixture);
            loadProfile(fixture, "armored.yml", """
                    schema-version: 1
                    id: nexus:armored
                    armor: 20.0
                    resistances:
                      fire: 0.5
                    """);
            DamageCalculation full = fixture.engine.calculate(request(
                    DamageType.FIRE, 100.0, "nexus:armored",
                    DamageMitigationMode.NEXUS_CUSTOM, Penetration.of(20.0, 0.5)));
            assertEquals(0.0, full.effectiveArmor(), 1.0e-9);
            assertEquals(0.0, full.effectiveResistance(), 1.0e-9);
            assertAmounts(full, 100.0, 100.0, 100.0);

            DamageCalculation excess = fixture.engine.calculate(request(
                    DamageType.FIRE, 100.0, "nexus:armored",
                    DamageMitigationMode.NEXUS_CUSTOM, Penetration.of(50.0, 1.0)));
            assertEquals(0.0, excess.effectiveArmor(), 1.0e-9);
            assertEquals(0.0, excess.effectiveResistance(), 1.0e-9);
            assertAmounts(excess, 100.0, 100.0, 100.0);

            Penetration maximum = new Penetration(
                    Penetration.MAX_ARMOR_PENETRATION, Penetration.MAX_RESISTANCE_PENETRATION);
            DamageCalculation capped = fixture.engine.calculate(request(
                    DamageType.FIRE, 100.0, "nexus:armored",
                    DamageMitigationMode.NEXUS_CUSTOM, maximum));
            assertEquals(0.0, capped.effectiveArmor(), 1.0e-9);
            assertEquals(0.0, capped.effectiveResistance(), 1.0e-9);
            assertAmounts(capped, 100.0, 100.0, 100.0);
        }
    }

    @Test
    void zeroArmorAndResistanceStayNonNegativeWithPenetration() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            start(fixture);
            loadProfile(fixture, "soft.yml", """
                    schema-version: 1
                    id: nexus:soft
                    armor: 0.0
                    resistances: {}
                    """);
            DamageCalculation calculation = fixture.engine.calculate(request(
                    DamageType.PHYSICAL, 37.5, "nexus:soft",
                    DamageMitigationMode.NEXUS_CUSTOM, Penetration.of(1000.0, 1.0)));
            assertTrue(calculation.valid(), calculation::reason);
            assertEquals(0.0, calculation.effectiveArmor(), 1.0e-9);
            assertEquals(0.0, calculation.effectiveResistance(), 1.0e-9);
            assertAmounts(calculation, 37.5, 37.5, 37.5);
        }
        try (EngineFixture fixture = new EngineFixture()) {
            start(fixture);
            loadProfile(fixture, "maximum.yml", """
                    schema-version: 1
                    id: nexus:maximum
                    armor: 1000000.0
                    resistances:
                      physical: 1.0
                    """);
            DamageCalculation blocked = fixture.engine.calculate(request(
                    DamageType.PHYSICAL, 10.0, "nexus:maximum",
                    DamageMitigationMode.NEXUS_CUSTOM, Penetration.NONE));
            assertTrue(blocked.valid(), blocked::reason);
            assertAmounts(blocked, 10.0, 0.0, 0.0);
            assertEquals(1_000_000.0, blocked.effectiveArmor(), 1.0e-9);
            assertEquals(1.0, blocked.effectiveResistance(), 1.0e-9);

            DamageCalculation opened = fixture.engine.calculate(request(
                    DamageType.PHYSICAL, 10.0, "nexus:maximum",
                    DamageMitigationMode.NEXUS_CUSTOM, new Penetration(
                            Penetration.MAX_ARMOR_PENETRATION,
                            Penetration.MAX_RESISTANCE_PENETRATION)));
            assertTrue(opened.valid(), opened::reason);
            assertTrue(Double.isFinite(opened.finalAmount()) && opened.finalAmount() >= 0.0);
            assertEquals(0.0, opened.effectiveArmor(), 1.0e-9);
            assertEquals(0.0, opened.effectiveResistance(), 1.0e-9);
            assertAmounts(opened, 10.0, 10.0, 10.0);
        }
    }

    @Test
    void invalidAndNonFinitePenetrationInputsAreRejectedAtTheBoundary() {
        assertThrows(IllegalArgumentException.class, () -> new Penetration(Double.NaN, 0.0));
        assertThrows(IllegalArgumentException.class,
                () -> new Penetration(Double.POSITIVE_INFINITY, 0.0));
        assertThrows(IllegalArgumentException.class,
                () -> new Penetration(Double.NEGATIVE_INFINITY, 0.0));
        assertThrows(IllegalArgumentException.class, () -> new Penetration(-0.0001, 0.0));
        assertThrows(IllegalArgumentException.class,
                () -> new Penetration(Penetration.MAX_ARMOR_PENETRATION + 0.1, 0.0));
        assertThrows(IllegalArgumentException.class, () -> new Penetration(0.0, Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> new Penetration(0.0, Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class,
                () -> new Penetration(0.0, Double.NEGATIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> new Penetration(0.0, -0.0001));
        assertThrows(IllegalArgumentException.class,
                () -> new Penetration(0.0, Penetration.MAX_RESISTANCE_PENETRATION + 0.1));
        assertThrows(NullPointerException.class, () -> new DamageRequest(
                REQUEST, null, null, null, TARGET, DamageType.PHYSICAL, 10.0,
                DamageProfile.DEFAULT_ID, Map.of(), DamageMitigationMode.PAPER_VANILLA,
                null, null));
        assertEquals(Penetration.NONE, Penetration.of(0.0, 0.0));
        assertEquals(Penetration.MAX_ARMOR_PENETRATION, 1_000_000.0);
        assertEquals(Penetration.MAX_RESISTANCE_PENETRATION, 1.0);
    }

    @Test
    void penetrationInteractsWithMitigationModifiersCriticalAndCaps() throws Exception {
        try (EngineFixture fixture = new EngineFixture(req -> 0.0)) {
            start(fixture);
            loadProfile(fixture, "armored.yml", """
                    schema-version: 1
                    id: nexus:armored
                    armor: 20.0
                    resistances:
                      fire: 0.5
                    limits:
                      max-damage: 120.0
                    """);
            CombatRegistration mitigation = fixture.engine.registerModifier(DamageModifier.global(
                    "test:shield", 0, DamageModifier.Operation.MITIGATION, 0.1));
            try {
                DamageRequest request = request(
                        REQUEST, DamageType.FIRE, 100.0, "nexus:armored",
                        DamageMitigationMode.NEXUS_CUSTOM,
                        Penetration.of(8.0, 0.2),
                        CriticalStrike.enabled(1.0, 2.0));
                DamageCalculation calculation = fixture.engine.calculate(request);
                assertTrue(calculation.valid(), calculation::reason);
                // Critical: 100 * 2 = 200. Mitigation modifier 10%: 180.
                // Effective armor 12: 168. Effective resistance 0.3: 117.6. Cap 120 -> 117.6.
                assertEquals(100.0, calculation.afterAdditive(), 1.0e-9);
                assertEquals(100.0, calculation.afterMultiplicative(), 1.0e-9);
                assertEquals(200.0, calculation.afterCritical(), 1.0e-9);
                assertEquals(12.0, calculation.effectiveArmor(), 1.0e-9);
                assertEquals(0.3, calculation.effectiveResistance(), 1.0e-9);
                assertEquals(117.6, calculation.afterMitigation(), 1.0e-9);
                assertEquals(117.6, calculation.finalAmount(), 1.0e-9);
                assertEquals(1, calculation.trace().size());

                // Full penetration removes profile armor/resistance but not the mitigation modifier.
                DamageCalculation full = fixture.engine.calculate(request(
                        REQUEST, DamageType.FIRE, 100.0, "nexus:armored",
                        DamageMitigationMode.NEXUS_CUSTOM,
                        Penetration.of(20.0, 0.5),
                        CriticalStrike.enabled(1.0, 2.0)));
                assertEquals(0.0, full.effectiveArmor(), 1.0e-9);
                assertEquals(0.0, full.effectiveResistance(), 1.0e-9);
                assertAmounts(full, 200.0, 180.0, 120.0);
                assertEquals(1, full.trace().size());
            } finally {
                mitigation.close();
            }
        }
    }

    @Test
    void capsApplyAfterPenetrationAndCritical() throws Exception {
        try (EngineFixture fixture = new EngineFixture(req -> 0.0)) {
            start(fixture);
            loadProfile(fixture, "capped.yml", """
                    schema-version: 1
                    id: nexus:capped
                    armor: 20.0
                    resistances:
                      fire: 0.5
                    limits:
                      max-damage: 50.0
                      type-caps:
                        fire: 20.0
                        'true': 25.0
                    """);
            DamageCalculation fire = fixture.engine.calculate(request(
                    REQUEST, DamageType.FIRE, 100.0, "nexus:capped",
                    DamageMitigationMode.NEXUS_CUSTOM,
                    Penetration.of(8.0, 0.2),
                    CriticalStrike.enabled(1.0, 2.0)));
            assertTrue(fire.valid(), fire::reason);
            // 200 - armor 12 = 188; * (1 - 0.3) = 131.6; type cap 20.
            assertEquals(200.0, fire.afterCritical(), 1.0e-9);
            assertEquals(131.6, fire.afterMitigation(), 1.0e-9);
            assertEquals(20.0, fire.finalAmount(), 1.0e-9);

            DamageCalculation trueDamage = fixture.engine.calculate(request(
                    REQUEST, DamageType.TRUE, 100.0, "nexus:capped",
                    DamageMitigationMode.NEXUS_CUSTOM,
                    Penetration.of(20.0, 0.5),
                    CriticalStrike.enabled(1.0, 2.0)));
            assertTrue(trueDamage.valid(), trueDamage::reason);
            // TRUE bypasses armor, resistance and penetration; critical applies; type cap 25.
            assertEquals(200.0, trueDamage.afterCritical(), 1.0e-9);
            assertEquals(200.0, trueDamage.afterMitigation(), 1.0e-9);
            assertEquals(25.0, trueDamage.finalAmount(), 1.0e-9);
            assertEquals(0.0, trueDamage.effectiveArmor(), 1.0e-9);
            assertEquals(0.0, trueDamage.effectiveResistance(), 1.0e-9);
        }
    }

    @Test
    void allMitigationModesRetainTheirDocumentedPenetrationSemantics() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            start(fixture);
            loadProfile(fixture, "armored.yml", """
                    schema-version: 1
                    id: nexus:armored
                    armor: 20.0
                    resistances:
                      fire: 0.5
                    """);
            CombatRegistration mitigation = fixture.engine.registerModifier(DamageModifier.global(
                    "test:shield", 0, DamageModifier.Operation.MITIGATION, 0.1));
            try {
                Penetration full = Penetration.of(20.0, 0.5);

                DamageCalculation paper = fixture.engine.calculate(request(
                        DamageType.FIRE, 100.0, "nexus:armored",
                        DamageMitigationMode.PAPER_VANILLA, full));
                assertTrue(paper.valid(), paper::reason);
                // Nexus applies only registered mitigation modifiers; profile armor/res and
                // request penetration do not apply to Paper's vanilla path.
                assertEquals(0.0, paper.effectiveArmor(), 1.0e-9);
                assertEquals(0.0, paper.effectiveResistance(), 1.0e-9);
                assertEquals(90.0, paper.afterMitigation(), 1.0e-9);
                assertEquals(90.0, paper.finalAmount(), 1.0e-9);
                assertEquals(1, paper.trace().size());

                DamageCalculation paperNoPen = fixture.engine.calculate(request(
                        DamageType.FIRE, 100.0, "nexus:armored",
                        DamageMitigationMode.PAPER_VANILLA, Penetration.NONE));
                assertEquals(paper, paperNoPen);

                DamageCalculation bypass = fixture.engine.calculate(request(
                        DamageType.FIRE, 100.0, "nexus:armored",
                        DamageMitigationMode.BYPASS_CUSTOM_MITIGATION, full));
                assertTrue(bypass.valid(), bypass::reason);
                assertEquals(0.0, bypass.effectiveArmor(), 1.0e-9);
                assertEquals(0.0, bypass.effectiveResistance(), 1.0e-9);
                assertEquals(100.0, bypass.afterMitigation(), 1.0e-9);
                assertEquals(100.0, bypass.finalAmount(), 1.0e-9);
                assertTrue(bypass.trace().isEmpty());

                DamageCalculation custom = fixture.engine.calculate(request(
                        DamageType.FIRE, 100.0, "nexus:armored",
                        DamageMitigationMode.NEXUS_CUSTOM, full));
                assertTrue(custom.valid(), custom::reason);
                // Mitigation modifier 10% still applies: 100 * 0.9 = 90; armor/res 0 after pen.
                assertEquals(0.0, custom.effectiveArmor(), 1.0e-9);
                assertEquals(0.0, custom.effectiveResistance(), 1.0e-9);
                assertEquals(90.0, custom.afterMitigation(), 1.0e-9);
                assertEquals(90.0, custom.finalAmount(), 1.0e-9);
                assertEquals(1, custom.trace().size());

                DamageCalculation trueDamage = fixture.engine.calculate(request(
                        DamageType.TRUE, 100.0, "nexus:armored",
                        DamageMitigationMode.NEXUS_CUSTOM, full));
                assertTrue(trueDamage.valid(), trueDamage::reason);
                assertEquals(0.0, trueDamage.effectiveArmor(), 1.0e-9);
                assertEquals(0.0, trueDamage.effectiveResistance(), 1.0e-9);
                assertEquals(100.0, trueDamage.afterMitigation(), 1.0e-9);
                assertEquals(100.0, trueDamage.finalAmount(), 1.0e-9);
                assertTrue(trueDamage.trace().isEmpty());
            } finally {
                mitigation.close();
            }
        }
    }

}
