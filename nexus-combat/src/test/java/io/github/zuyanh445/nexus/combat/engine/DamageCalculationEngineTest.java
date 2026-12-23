package io.github.zuyanh445.nexus.combat.engine;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.combat.CombatRegistration;
import io.github.zuyanh445.nexus.api.combat.DamageAppliedEvent;
import io.github.zuyanh445.nexus.api.combat.DamageCalculation;
import io.github.zuyanh445.nexus.api.combat.DamageCalculationEvent;
import io.github.zuyanh445.nexus.api.combat.DamageMitigationMode;
import io.github.zuyanh445.nexus.api.combat.DamageModifier;
import io.github.zuyanh445.nexus.api.combat.DamageRequest;
import io.github.zuyanh445.nexus.api.combat.DamageResult;
import io.github.zuyanh445.nexus.api.combat.DamageType;
import io.github.zuyanh445.nexus.api.combat.ProfileReloadResult;
import io.github.zuyanh445.nexus.combat.application.ApplicationOutcome;
import io.github.zuyanh445.nexus.combat.support.EngineFixture;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DamageCalculationEngineTest {

    private static final UUID TARGET = UUID.fromString("00000000-0000-0000-0000-000000000101");
    private static final UUID ACTOR = UUID.fromString("00000000-0000-0000-0000-000000000102");
    private static final UUID ENTITY = UUID.fromString("00000000-0000-0000-0000-000000000103");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000104");
    private static final String ARMORED_PROFILE = """
            schema-version: 1
            id: nexus:armored
            armor: 20.0
            resistances:
              physical: 0.5
              fire: 0.25
            limits:
              max-damage: 1000.0
              type-caps:
                fire: 100.0
            """;

    @TempDir
    Path tempDir;

    private static DamageRequest request(
            UUID targetId,
            UUID actorId,
            UUID entityId,
            DamageType type,
            double base,
            String profileId,
            DamageMitigationMode mode) {
        return new DamageRequest(
                UUID.randomUUID(), actorId, entityId, null, targetId, type, base,
                profileId, Map.of(), mode);
    }

    private static DamageRequest simple(DamageType type, double base, DamageMitigationMode mode) {
        return request(TARGET, null, null, type, base, DamageRequest.DEFAULT_PROFILE_ID, mode);
    }

    private void start(EngineFixture fixture) throws Exception {
        ProfileReloadResult result = fixture.engine.start(tempDir.resolve("profiles")).get(5, SECONDS);
        assertTrue(result.success(), () -> "errors: " + result.errors());
    }

    private void loadProfile(EngineFixture fixture, String fileName, String yaml) throws Exception {
        Path dir = tempDir.resolve("profiles");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(fileName), yaml);
        ProfileReloadResult result = fixture.engine.reloadProfiles().get(5, SECONDS);
        assertTrue(result.success(), () -> "errors: " + result.errors());
    }

    private static void assertAmounts(
            DamageCalculation calculation,
            double afterAdditive,
            double afterMultiplicative,
            double afterMitigation,
            double finalAmount) {
        assertEquals(afterAdditive, calculation.afterAdditive(), 1.0e-9);
        assertEquals(afterMultiplicative, calculation.afterMultiplicative(), 1.0e-9);
        assertEquals(afterMitigation, calculation.afterMitigation(), 1.0e-9);
        assertEquals(finalAmount, calculation.finalAmount(), 1.0e-9);
    }

    @Test
    void calculationWithoutModifiersPreservesAllStagesDeterministically() {
        try (EngineFixture fixture = new EngineFixture()) {
            DamageRequest request = simple(DamageType.PHYSICAL, 12.5, DamageMitigationMode.PAPER_VANILLA);
            DamageCalculation first = fixture.engine.calculate(request);
            DamageCalculation second = fixture.engine.calculate(request);
            assertTrue(first.valid());
            assertEquals(DamageCalculation.Status.CALCULATED, first.status());
            assertEquals(12.5, first.requestedAmount(), 1.0e-9);
            assertAmounts(first, 12.5, 12.5, 12.5, 12.5);
            assertTrue(first.trace().isEmpty());
            assertEquals("", first.reason());
            assertEquals(first, second);
            List<DamageCalculationEvent> events = fixture.events.published(DamageCalculationEvent.class);
            assertEquals(2, events.size());
            assertEquals(request, events.getLast().request());
            assertEquals(first, events.getLast().calculation());
        }
    }

    @Test
    void additiveStageAddsFlatValuesAndClampsNegativeAndHardCeiling() {
        try (EngineFixture fixture = new EngineFixture()) {
            CombatRegistration plus = fixture.engine.registerModifier(DamageModifier.global(
                    "test:plus", 0, DamageModifier.Operation.ADDITIVE, 4.0));
            CombatRegistration more = fixture.engine.registerModifier(DamageModifier.global(
                    "test:more", 0, DamageModifier.Operation.ADDITIVE, 2.5));
            CombatRegistration minus = fixture.engine.registerModifier(DamageModifier.global(
                    "test:minus", 0, DamageModifier.Operation.ADDITIVE, -1.0));
            try {
                DamageCalculation calculation = fixture.engine.calculate(
                        simple(DamageType.PHYSICAL, 10.0, DamageMitigationMode.PAPER_VANILLA));
                assertAmounts(calculation, 15.5, 15.5, 15.5, 15.5);
                assertEquals(3, calculation.trace().size());
            } finally {
                plus.close();
                more.close();
                minus.close();
            }
        }
        try (EngineFixture fixture = new EngineFixture()) {
            CombatRegistration negative = fixture.engine.registerModifier(DamageModifier.global(
                    "test:negative", 0, DamageModifier.Operation.ADDITIVE, -5.0));
            try {
                DamageCalculation clamped = fixture.engine.calculate(
                        simple(DamageType.PHYSICAL, 2.0, DamageMitigationMode.PAPER_VANILLA));
                assertAmounts(clamped, 0.0, 0.0, 0.0, 0.0);
            } finally {
                negative.close();
            }
        }
        try (EngineFixture fixture = new EngineFixture()) {
            CombatRegistration longCap = fixture.engine.registerModifier(DamageModifier.global(
                    "test:cap", 0, DamageModifier.Operation.ADDITIVE, 500_000.0));
            try {
                DamageCalculation clamped = fixture.engine.calculate(simple(
                        DamageType.PHYSICAL, DamageRequest.MAX_BASE_AMOUNT,
                        DamageMitigationMode.PAPER_VANILLA));
                assertEquals(DamageRequest.MAX_BASE_AMOUNT, clamped.afterAdditive(), 1.0e-9);
                assertEquals(DamageRequest.MAX_BASE_AMOUNT, clamped.finalAmount(), 1.0e-9);
            } finally {
                longCap.close();
            }
        }
    }

    @Test
    void multiplicativeStageUsesPercentFactorsAndRunsAfterAdditives() {
        try (EngineFixture fixture = new EngineFixture()) {
            CombatRegistration add = fixture.engine.registerModifier(DamageModifier.global(
                    "test:add", 10, DamageModifier.Operation.ADDITIVE, 10.0));
            CombatRegistration half = fixture.engine.registerModifier(DamageModifier.global(
                    "test:half", 0, DamageModifier.Operation.MULTIPLICATIVE, 50.0));
            CombatRegistration fifth = fixture.engine.registerModifier(DamageModifier.global(
                    "test:fifth", 0, DamageModifier.Operation.MULTIPLICATIVE, 20.0));
            CombatRegistration cut = fixture.engine.registerModifier(DamageModifier.global(
                    "test:cut", 0, DamageModifier.Operation.MULTIPLICATIVE, -50.0));
            try {
                DamageCalculation calculation = fixture.engine.calculate(
                        simple(DamageType.PHYSICAL, 10.0, DamageMitigationMode.PAPER_VANILLA));
                // (10 + 10) * 1.5 * 1.2 * 0.5 = 18
                assertAmounts(calculation, 20.0, 18.0, 18.0, 18.0);
                assertTrue(calculation.trace().stream()
                        .filter(entry -> entry.operation() == DamageModifier.Operation.ADDITIVE)
                        .allMatch(entry -> entry.priority() == 10));
            } finally {
                add.close();
                half.close();
                fifth.close();
                cut.close();
            }
        }
    }

    @Test
    void modifierOrderIsPriorityThenOperationClassThenId() {
        try (EngineFixture fixture = new EngineFixture()) {
            List<String> invocationOrder = new ArrayList<>();
            List<CombatRegistration> handles = new ArrayList<>();
            handles.add(registerLogging(fixture, invocationOrder, "test:z-add", 5,
                    DamageModifier.Operation.ADDITIVE, 1.0));
            handles.add(registerLogging(fixture, invocationOrder, "test:a-mit", 5,
                    DamageModifier.Operation.MITIGATION, 0.1));
            handles.add(registerLogging(fixture, invocationOrder, "test:m-mul", 5,
                    DamageModifier.Operation.MULTIPLICATIVE, 10.0));
            handles.add(registerLogging(fixture, invocationOrder, "test:low", 1,
                    DamageModifier.Operation.ADDITIVE, 1.0));
            handles.add(registerLogging(fixture, invocationOrder, "test:b-add", 5,
                    DamageModifier.Operation.ADDITIVE, 2.0));
            try {
                DamageCalculation calculation = fixture.engine.calculate(
                        simple(DamageType.PHYSICAL, 100.0, DamageMitigationMode.PAPER_VANILLA));
                List<String> expectedOrder = List.of(
                        "test:low", "test:b-add", "test:z-add", "test:m-mul", "test:a-mit");
                assertEquals(expectedOrder, invocationOrder);
                assertEquals(expectedOrder,
                        calculation.trace().stream().map(entry -> entry.modifierId()).toList());
                // Additives: 100 + 1 + 2 + 1 = 104; multiplicative +10% => 114.4; mitigation 10% => 102.96
                assertAmounts(calculation, 104.0, 114.4, 102.96, 102.96);
            } finally {
                for (CombatRegistration handle : handles) {
                    handle.close();
                }
            }
        }
    }

    private static CombatRegistration registerLogging(
            EngineFixture fixture,
            List<String> invocationOrder,
            String id,
            int priority,
            DamageModifier.Operation operation,
            double value) {
        return fixture.engine.registerModifier(new DamageModifier(
                id, priority, DamageModifier.Scope.GLOBAL, null, operation,
                request -> {
                    invocationOrder.add(id);
                    return value;
                }));
    }

    @Test
    void scopesMatchOnlyTheirTargetSourceTypeOrGlobalRequest() {
        try (EngineFixture fixture = new EngineFixture()) {
            List<CombatRegistration> handles = List.of(
                    fixture.engine.registerModifier(DamageModifier.global(
                            "test:global", 0, DamageModifier.Operation.ADDITIVE, 1.0)),
                    fixture.engine.registerModifier(DamageModifier.source(
                            "test:actor", 0, ACTOR, DamageModifier.Operation.ADDITIVE, 2.0)),
                    fixture.engine.registerModifier(DamageModifier.source(
                            "test:entity", 0, ENTITY, DamageModifier.Operation.ADDITIVE, 4.0)),
                    fixture.engine.registerModifier(DamageModifier.source(
                            "test:other-source", 0, OTHER, DamageModifier.Operation.ADDITIVE, 8.0)),
                    fixture.engine.registerModifier(DamageModifier.target(
                            "test:target", 0, TARGET, DamageModifier.Operation.ADDITIVE, 16.0)),
                    fixture.engine.registerModifier(DamageModifier.target(
                            "test:other-target", 0, OTHER, DamageModifier.Operation.ADDITIVE, 32.0)),
                    fixture.engine.registerModifier(DamageModifier.damageType(
                            "test:fire", 0, DamageType.FIRE, DamageModifier.Operation.ADDITIVE, 64.0)),
                    fixture.engine.registerModifier(DamageModifier.damageType(
                            "test:ice", 0, DamageType.ICE, DamageModifier.Operation.ADDITIVE, 128.0)));
            try {
                DamageRequest fire = request(
                        TARGET, ACTOR, ENTITY, DamageType.FIRE, 10.0,
                        DamageRequest.DEFAULT_PROFILE_ID, DamageMitigationMode.PAPER_VANILLA);
                DamageCalculation calculation = fixture.engine.calculate(fire);
                assertEquals(97.0, calculation.finalAmount(), 1.0e-9);
                assertEquals(
                        List.of("test:actor", "test:entity", "test:fire",
                                "test:global", "test:target"),
                        calculation.trace().stream().map(entry -> entry.modifierId()).toList());

                DamageCalculation ice = fixture.engine.calculate(request(
                        TARGET, null, null, DamageType.ICE, 10.0,
                        DamageRequest.DEFAULT_PROFILE_ID, DamageMitigationMode.PAPER_VANILLA));
                // global + target + ice = 1 + 16 + 128
                assertEquals(155.0, ice.finalAmount(), 1.0e-9);
            } finally {
                for (CombatRegistration handle : handles) {
                    handle.close();
                }
            }
        }
    }

    @Test
    void mitigationModesApplyDifferentStages() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            start(fixture);
            loadProfile(fixture, "armored.yml", ARMORED_PROFILE);
            AtomicInteger mitigationInvocations = new AtomicInteger();
            CombatRegistration mitigation = fixture.engine.registerModifier(new DamageModifier(
                    "test:shield", 0, DamageModifier.Scope.GLOBAL, null,
                    DamageModifier.Operation.MITIGATION,
                    request -> {
                        mitigationInvocations.incrementAndGet();
                        return 0.1;
                    }));
            try {
                DamageRequest paper = request(
                        TARGET, null, null, DamageType.PHYSICAL, 100.0, "nexus:armored",
                        DamageMitigationMode.PAPER_VANILLA);
                DamageCalculation paperResult = fixture.engine.calculate(paper);
                // Profile armor/resistance skipped; registered mitigation modifier applies (10%).
                assertAmounts(paperResult, 100.0, 100.0, 90.0, 90.0);
                assertTrue(paperResult.trace().stream()
                        .anyMatch(entry -> entry.modifierId().equals("test:shield")));
                assertEquals(1, mitigationInvocations.get());

                DamageRequest bypass = request(
                        TARGET, null, null, DamageType.PHYSICAL, 100.0, "nexus:armored",
                        DamageMitigationMode.BYPASS_CUSTOM_MITIGATION);
                DamageCalculation bypassResult = fixture.engine.calculate(bypass);
                assertAmounts(bypassResult, 100.0, 100.0, 100.0, 100.0);
                assertFalse(bypassResult.trace().stream()
                        .anyMatch(entry -> entry.modifierId().equals("test:shield")));
                assertEquals(1, mitigationInvocations.get(), "bypassed mitigation modifier must not run");

                DamageRequest custom = request(
                        TARGET, null, null, DamageType.FIRE, 100.0, "nexus:armored",
                        DamageMitigationMode.NEXUS_CUSTOM);
                DamageCalculation customResult = fixture.engine.calculate(custom);
                // 100 * (1 - 0.1) = 90; - armor 20 = 70; * (1 - 0.25 fire) = 52.5
                assertAmounts(customResult, 100.0, 100.0, 52.5, 52.5);
                assertEquals(2, mitigationInvocations.get());

                DamageRequest customPhysical = request(
                        TARGET, null, null, DamageType.PHYSICAL, 100.0, "nexus:armored",
                        DamageMitigationMode.NEXUS_CUSTOM);
                DamageCalculation physicalResult = fixture.engine.calculate(customPhysical);
                // 100 * 0.9 = 90; - 20 = 70; * (1 - 0.5) = 35
                assertAmounts(physicalResult, 100.0, 100.0, 35.0, 35.0);
            } finally {
                mitigation.close();
            }
        }
    }

    @Test
    void armorAndResistanceBoundariesClampAtZero() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            start(fixture);
            loadProfile(fixture, "boundaries.yml", """
                    schema-version: 1
                    id: nexus:boundaries
                    armor: 20.0
                    resistances:
                      fire: 1.0
                      ice: 0.0
                    """);
            {
                DamageRequest fire = request(
                        TARGET, null, null, DamageType.FIRE, 100.0, "nexus:boundaries",
                        DamageMitigationMode.NEXUS_CUSTOM);
                DamageCalculation fireResult = fixture.engine.calculate(fire);
                // (100 - 20) * (1 - 1) = 0
                assertAmounts(fireResult, 100.0, 100.0, 0.0, 0.0);

                DamageRequest ice = request(
                        TARGET, null, null, DamageType.ICE, 10.0, "nexus:boundaries",
                        DamageMitigationMode.NEXUS_CUSTOM);
                // max(0, 10 - 20) * (1 - 0) = 0
                assertAmounts(fixture.engine.calculate(ice), 10.0, 10.0, 0.0, 0.0);

                DamageRequest iceLarge = request(
                        TARGET, null, null, DamageType.ICE, 50.0, "nexus:boundaries",
                        DamageMitigationMode.NEXUS_CUSTOM);
                // (50 - 20) * 1 = 30
                assertAmounts(fixture.engine.calculate(iceLarge), 50.0, 50.0, 30.0, 30.0);

                DamageRequest arcane = request(
                        TARGET, null, null, DamageType.ARCANE, 50.0, "nexus:boundaries",
                        DamageMitigationMode.NEXUS_CUSTOM);
                // no resistance configured -> (50 - 20) * 1 = 30
                assertAmounts(fixture.engine.calculate(arcane), 50.0, 50.0, 30.0, 30.0);
            }
        }
    }

    @Test
    void trueDamageBypassesNexusMitigationButStillHonorsCaps() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            start(fixture);
            loadProfile(fixture, "capped.yml", """
                    schema-version: 1
                    id: nexus:capped
                    armor: 20.0
                    resistances:
                      physical: 0.9
                    limits:
                      max-damage: 30.0
                      type-caps:
                        'true': 25.0
                    """);
            AtomicInteger mitigationInvocations = new AtomicInteger();
            CombatRegistration mitigation = fixture.engine.registerModifier(new DamageModifier(
                    "test:shield", 0, DamageModifier.Scope.GLOBAL, null,
                    DamageModifier.Operation.MITIGATION,
                    request -> {
                        mitigationInvocations.incrementAndGet();
                        return 0.5;
                    }));
            try {
                DamageRequest trueCustom = request(
                        TARGET, null, null, DamageType.TRUE, 100.0, "nexus:capped",
                        DamageMitigationMode.NEXUS_CUSTOM);
                DamageCalculation result = fixture.engine.calculate(trueCustom);
                assertAmounts(result, 100.0, 100.0, 100.0, 25.0);
                assertTrue(result.trace().isEmpty());
                assertEquals(0, mitigationInvocations.get());

                DamageRequest truePaper = request(
                        TARGET, null, null, DamageType.TRUE, 40.0, "nexus:capped",
                        DamageMitigationMode.PAPER_VANILLA);
                DamageCalculation paperResult = fixture.engine.calculate(truePaper);
                assertAmounts(paperResult, 40.0, 40.0, 40.0, 25.0);
                assertEquals(0, mitigationInvocations.get());

                DamageRequest physical = request(
                        TARGET, null, null, DamageType.PHYSICAL, 100.0, "nexus:capped",
                        DamageMitigationMode.NEXUS_CUSTOM);
                DamageCalculation physicalResult = fixture.engine.calculate(physical);
                // (100 * 0.5 - 20) * 0.1 = 3.0
                assertAmounts(physicalResult, 100.0, 100.0, 3.0, 3.0);
                assertEquals(1, mitigationInvocations.get());
            } finally {
                mitigation.close();
            }
        }
    }

    @Test
    void profileGlobalAndTypeCapsChooseSmallestApplicableCap() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            start(fixture);
            loadProfile(fixture, "caps.yml", """
                    schema-version: 1
                    id: nexus:capped
                    armor: 0.0
                    resistances: {}
                    limits:
                      max-damage: 50.0
                      type-caps:
                        fire: 20.0
                        physical: 80.0
                        ice: 0.0
                    """);
            {
                DamageCalculation fire = fixture.engine.calculate(request(
                        TARGET, null, null, DamageType.FIRE, 100.0, "nexus:capped",
                        DamageMitigationMode.PAPER_VANILLA));
                assertAmounts(fire, 100.0, 100.0, 100.0, 20.0);

                DamageCalculation physical = fixture.engine.calculate(request(
                        TARGET, null, null, DamageType.PHYSICAL, 100.0, "nexus:capped",
                        DamageMitigationMode.PAPER_VANILLA));
                assertAmounts(physical, 100.0, 100.0, 100.0, 50.0);

                DamageCalculation ice = fixture.engine.calculate(request(
                        TARGET, null, null, DamageType.ICE, 100.0, "nexus:capped",
                        DamageMitigationMode.PAPER_VANILLA));
                assertAmounts(ice, 100.0, 100.0, 100.0, 0.0);

                DamageCalculation arcane = fixture.engine.calculate(request(
                        TARGET, null, null, DamageType.ARCANE, 100.0, "nexus:capped",
                        DamageMitigationMode.PAPER_VANILLA));
                assertAmounts(arcane, 100.0, 100.0, 100.0, 50.0);
            }
        }
    }

    @Test
    void modifierExceptionAndInvalidOutputsRejectCalculationSafely() {
        double[][] invalidValues = {
                {Double.NaN, 0},
                {Double.POSITIVE_INFINITY, 0},
                {Double.NEGATIVE_INFINITY, 0},
                {DamageModifier.MAX_ADDITIVE_VALUE + 1.0, 0},
                {-DamageModifier.MAX_ADDITIVE_VALUE - 1.0, 0},
                {100.1, 1},
                {-100.1, 1},
                {1.01, 2},
                {-0.01, 2}
        };
        DamageModifier.Operation[] operations = {
                DamageModifier.Operation.ADDITIVE,
                DamageModifier.Operation.MULTIPLICATIVE,
                DamageModifier.Operation.MITIGATION
        };
        try (EngineFixture fixture = new EngineFixture()) {
            DamageRequest request = simple(DamageType.PHYSICAL, 10.0, DamageMitigationMode.PAPER_VANILLA);
            for (int index = 0; index < invalidValues.length; index++) {
                double invalid = invalidValues[index][0];
                DamageModifier.Operation operation = operations[(int) invalidValues[index][1]];
                CombatRegistration handle = fixture.engine.registerModifier(new DamageModifier(
                        "test:invalid-" + index, 0, DamageModifier.Scope.GLOBAL, null,
                        operation, req -> invalid));
                try {
                    DamageCalculation calculation = fixture.engine.calculate(request);
                    assertFalse(calculation.valid(), "case " + index);
                    assertEquals(DamageCalculation.Status.REJECTED, calculation.status());
                    assertEquals(10.0, calculation.requestedAmount(), 1.0e-9);
                    assertTrue(calculation.trace().isEmpty());
                    assertTrue(calculation.reason().contains("test:invalid-" + index),
                            calculation.reason());
                    assertTrue(calculation.reason().contains("invalid value"), calculation.reason());
                } finally {
                    handle.close();
                }
            }

            CombatRegistration throwing = fixture.engine.registerModifier(new DamageModifier(
                    "test:boom", 0, DamageModifier.Scope.GLOBAL, null,
                    DamageModifier.Operation.ADDITIVE,
                    req -> {
                        throw new IllegalStateException("boom");
                    }));
            try {
                DamageCalculation calculation = fixture.engine.calculate(request);
                assertFalse(calculation.valid());
                assertTrue(calculation.reason().contains("test:boom"));
                assertTrue(calculation.reason().contains("boom"));
                assertTrue(calculation.trace().isEmpty());
            } finally {
                throwing.close();
            }
            assertEquals(10.0, fixture.engine.calculate(request).finalAmount(), 1.0e-9);
        }
    }

    @Test
    void recursiveCalculateAndApplyFromModifierAreBlocked() {
        try (EngineFixture fixture = new EngineFixture()) {
            DamageRequest request = simple(DamageType.PHYSICAL, 10.0, DamageMitigationMode.PAPER_VANILLA);
            AtomicReference<DamageCalculation> nestedCalculation = new AtomicReference<>();
            CombatRegistration calcHandle = fixture.engine.registerModifier(new DamageModifier(
                    "test:nested-calc", 0, DamageModifier.Scope.GLOBAL, null,
                    DamageModifier.Operation.ADDITIVE,
                    req -> {
                        nestedCalculation.set(fixture.engine.calculate(req));
                        return 2.0;
                    }));
            try {
                DamageCalculation outer = fixture.engine.calculate(request);
                assertTrue(outer.valid());
                assertEquals(12.0, outer.finalAmount(), 1.0e-9);
                assertNotNull(nestedCalculation.get());
                assertFalse(nestedCalculation.get().valid());
                assertTrue(nestedCalculation.get().reason().contains("Recursive damage submission"));
            } finally {
                calcHandle.close();
            }
            fixture.events.clear();

            AtomicReference<Throwable> nestedApplyFailure = new AtomicReference<>();
            CombatRegistration applyHandle = fixture.engine.registerModifier(new DamageModifier(
                    "test:nested-apply", 0, DamageModifier.Scope.GLOBAL, null,
                    DamageModifier.Operation.ADDITIVE,
                    req -> {
                        CompletableFuture<DamageResult> nested = fixture.engine.apply(req);
                        try {
                            nested.join();
                        } catch (CompletionException error) {
                            nestedApplyFailure.set(error.getCause());
                        }
                        return 3.0;
                    }));
            try {
                CompletableFuture<DamageResult> outer = fixture.engine.apply(request);
                assertEquals(1, fixture.adapter.calls().size());
                fixture.adapter.completeLast(ApplicationOutcome.applied(13.0, 13.0));
                DamageResult result = outer.join();
                assertEquals(DamageResult.Status.APPLIED, result.status());
                assertEquals(13.0, result.calculation().finalAmount(), 1.0e-9);
                assertTrue(nestedApplyFailure.get() instanceof IllegalStateException);
                assertTrue(nestedApplyFailure.get().getMessage().contains("Recursive damage submission"));
                assertEquals(1, fixture.adapter.calls().size());
                assertEquals(1, fixture.events.published(DamageCalculationEvent.class).size());
                assertEquals(1, fixture.events.published(DamageAppliedEvent.class).size());
            } finally {
                applyHandle.close();
            }
        }
    }

    @Test
    void concurrentCalculationsAreDeterministicAndThreadSafe() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            CombatRegistration add = fixture.engine.registerModifier(DamageModifier.global(
                    "test:add", 0, DamageModifier.Operation.ADDITIVE, 5.0));
            CombatRegistration multiply = fixture.engine.registerModifier(DamageModifier.global(
                    "test:mul", 0, DamageModifier.Operation.MULTIPLICATIVE, 50.0));
            try {
                DamageRequest request = simple(
                        DamageType.PHYSICAL, 10.0, DamageMitigationMode.PAPER_VANILLA);
                int threads = 8;
                int perThread = 40;
                ExecutorService workers = Executors.newFixedThreadPool(threads);
                List<Future<List<DamageCalculation>>> submitted = new ArrayList<>();
                try {
                    for (int worker = 0; worker < threads; worker++) {
                        submitted.add(workers.submit(() -> {
                            List<DamageCalculation> results = new ArrayList<>();
                            for (int index = 0; index < perThread; index++) {
                                results.add(fixture.engine.calculate(request));
                            }
                            return results;
                        }));
                    }
                    List<DamageCalculation> all = new ArrayList<>();
                    for (Future<List<DamageCalculation>> future : submitted) {
                        all.addAll(future.get(20, SECONDS));
                    }
                    assertEquals(threads * perThread, all.size());
                    for (DamageCalculation calculation : all) {
                        assertTrue(calculation.valid());
                        assertAmounts(calculation, 15.0, 22.5, 22.5, 22.5);
                        assertEquals(2, calculation.trace().size());
                        assertEquals("test:add", calculation.trace().get(0).modifierId());
                        assertEquals("test:mul", calculation.trace().get(1).modifierId());
                    }
                } finally {
                    workers.shutdownNow();
                }
            } finally {
                add.close();
                multiply.close();
            }
        }
    }

    @Test
    void snapshotsAreImmutableAndReflectRegistrationClose() {
        try (EngineFixture fixture = new EngineFixture()) {
            assertTrue(fixture.engine.profiles().containsKey(DamageRequest.DEFAULT_PROFILE_ID));
            assertTrue(fixture.engine.profile(DamageRequest.DEFAULT_PROFILE_ID).isPresent());
            assertTrue(fixture.engine.profile(null).isEmpty());
            assertTrue(fixture.engine.profile("nexus:missing").isEmpty());
            assertThrows(UnsupportedOperationException.class,
                    () -> fixture.engine.profiles().put("nexus:x", io.github.zuyanh445.nexus.api.combat.DamageProfile.DEFAULT));

            CombatRegistration handle = fixture.engine.registerModifier(DamageModifier.global(
                    "test:snap", 0, DamageModifier.Operation.ADDITIVE, 5.0));
            DamageRequest request = simple(DamageType.PHYSICAL, 10.0, DamageMitigationMode.PAPER_VANILLA);
            assertEquals(15.0, fixture.engine.calculate(request).finalAmount(), 1.0e-9);
            handle.close();
            assertEquals(10.0, fixture.engine.calculate(request).finalAmount(), 1.0e-9);
        }
    }

    @Test
    void missingProfileUnsupportedTypeAndClosedEngineReturnRejectedCalculations() {
        EngineFixture fixture = new EngineFixture();
        try {
            DamageRequest missingProfile = request(
                    TARGET, null, null, DamageType.PHYSICAL, 10.0, "nexus:missing",
                    DamageMitigationMode.PAPER_VANILLA);
            DamageCalculation missing = fixture.engine.calculate(missingProfile);
            assertFalse(missing.valid());
            assertTrue(missing.reason().contains("Unknown combat profile: nexus:missing"));
            assertEquals(10.0, missing.requestedAmount(), 1.0e-9);

            DamageRequest customType = request(
                    TARGET, null, null, new DamageType("example:void"), 10.0,
                    DamageRequest.DEFAULT_PROFILE_ID, DamageMitigationMode.PAPER_VANILLA);
            DamageCalculation unsupported = fixture.engine.calculate(customType);
            assertFalse(unsupported.valid());
            assertTrue(unsupported.reason().contains("Unsupported damage type: example:void"));

            fixture.events.clear();
            fixture.engine.close();
            DamageCalculation closed = fixture.engine.calculate(
                    simple(DamageType.PHYSICAL, 10.0, DamageMitigationMode.PAPER_VANILLA));
            assertFalse(closed.valid());
            assertTrue(closed.reason().contains("NexusCombat is disabled"));
            assertTrue(fixture.events.published().isEmpty());
        } finally {
            fixture.close();
        }
    }

    @Test
    void eventBusFailureDoesNotBreakCalculationOrApplication() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            start(fixture);
            fixture.events.failOnPublish(true);
            DamageCalculation calculation = fixture.engine.calculate(
                    simple(DamageType.PHYSICAL, 10.0, DamageMitigationMode.PAPER_VANILLA));
            assertTrue(calculation.valid());
            assertEquals(10.0, calculation.finalAmount(), 1.0e-9);

            CompletableFuture<DamageResult> future = fixture.engine.apply(
                    simple(DamageType.PHYSICAL, 10.0, DamageMitigationMode.PAPER_VANILLA));
            fixture.adapter.completeLast(ApplicationOutcome.applied(10.0, 10.0));
            DamageResult result = future.get(5, SECONDS);
            assertEquals(DamageResult.Status.APPLIED, result.status());
            assertEquals(10.0, result.observedHealthDelta(), 1.0e-9);
        }
    }

    @Test
    void profileLoaderFailureKeepsDefaultProfile() throws Exception {
        try (EngineFixture fixture = new EngineFixture()) {
            start(fixture);
            Path dir = tempDir.resolve("profiles");
            Files.writeString(dir.resolve("broken.yml"), "schema-version: 1\nid: Bad ID\narmor: -1\n");
            ProfileReloadResult result = fixture.engine.reloadProfiles().get(5, SECONDS);
            assertFalse(result.success());
            assertEquals(1, result.profileCount());
            assertEquals(1, fixture.engine.profiles().size());
            assertTrue(fixture.engine.profiles().containsKey(DamageRequest.DEFAULT_PROFILE_ID));
        }
    }
}
