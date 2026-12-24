package io.github.zuyanh445.nexus.combat.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.combat.CombatApi;
import io.github.zuyanh445.nexus.api.combat.CriticalStrike;
import io.github.zuyanh445.nexus.api.combat.CriticalStrikeResult;
import io.github.zuyanh445.nexus.api.combat.DamageAppliedEvent;
import io.github.zuyanh445.nexus.api.combat.DamageCalculation;
import io.github.zuyanh445.nexus.api.combat.DamageCalculationEvent;
import io.github.zuyanh445.nexus.api.combat.DamageLimits;
import io.github.zuyanh445.nexus.api.combat.DamageMitigationMode;
import io.github.zuyanh445.nexus.api.combat.DamageModifier;
import io.github.zuyanh445.nexus.api.combat.DamageProfile;
import io.github.zuyanh445.nexus.api.combat.DamageRequest;
import io.github.zuyanh445.nexus.api.combat.DamageResult;
import io.github.zuyanh445.nexus.api.combat.DamageTraceEntry;
import io.github.zuyanh445.nexus.api.combat.DamageType;
import io.github.zuyanh445.nexus.api.combat.Penetration;
import io.github.zuyanh445.nexus.api.combat.ProfileReloadResult;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DamageContractsTest {

    private static final UUID TARGET = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ACTOR = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID ENTITY = UUID.fromString("00000000-0000-0000-0000-000000000003");

    private static DamageRequest request(double baseAmount, Map<String, Double> context) {
        return new DamageRequest(
                UUID.randomUUID(), null, null, null, TARGET, DamageType.PHYSICAL, baseAmount,
                DamageRequest.DEFAULT_PROFILE_ID, context, DamageMitigationMode.PAPER_VANILLA);
    }

    @Test
    void serviceKeyUsesNexusCombatIdentifier() {
        assertEquals("nexus:combat", CombatApi.SERVICE_KEY.id());
        assertEquals("nexus", CombatApi.SERVICE_KEY.namespace());
        assertEquals("combat", CombatApi.SERVICE_KEY.key());
        assertEquals(CombatApi.class, CombatApi.SERVICE_KEY.type());
    }

    @Test
    void damageTypeExposesStableBuiltInsAndValidatesIds() {
        assertEquals(
                List.of("PHYSICAL", "FIRE", "ICE", "LIGHTNING", "POISON", "ARCANE", "TRUE"),
                DamageType.builtIns().stream().map(DamageType::id).toList());
        assertTrue(DamageType.TRUE.isTrueDamage());
        assertFalse(DamageType.FIRE.isTrueDamage());
        assertTrue(DamageType.FIRE.isBuiltIn());
        assertEquals(new DamageType("example:void"), new DamageType("example:void"));
        assertFalse(new DamageType("example:void").isBuiltIn());

        assertThrows(IllegalArgumentException.class, () -> new DamageType("fire"));
        assertThrows(IllegalArgumentException.class, () -> new DamageType("Example:void"));
        assertThrows(IllegalArgumentException.class, () -> new DamageType("example:"));
        assertThrows(IllegalArgumentException.class, () -> new DamageType("not namespaced"));
        assertThrows(IllegalArgumentException.class, () -> new DamageType(""));
        assertThrows(NullPointerException.class, () -> new DamageType(null));
        assertThrows(UnsupportedOperationException.class, () -> DamageType.builtIns().add(DamageType.FIRE));
    }

    @Test
    void damageRequestRejectsNullRequiredFieldsAndInvalidNumbers() {
        assertThrows(NullPointerException.class, () -> new DamageRequest(
                null, null, null, null, TARGET, DamageType.PHYSICAL, 1.0,
                null, Map.of(), DamageMitigationMode.PAPER_VANILLA));
        assertThrows(NullPointerException.class, () -> new DamageRequest(
                UUID.randomUUID(), null, null, null, null, DamageType.PHYSICAL, 1.0,
                null, Map.of(), DamageMitigationMode.PAPER_VANILLA));
        assertThrows(NullPointerException.class, () -> new DamageRequest(
                UUID.randomUUID(), null, null, null, TARGET, null, 1.0,
                null, Map.of(), DamageMitigationMode.PAPER_VANILLA));
        assertThrows(NullPointerException.class, () -> new DamageRequest(
                UUID.randomUUID(), null, null, null, TARGET, DamageType.PHYSICAL, 1.0,
                null, null, DamageMitigationMode.PAPER_VANILLA));
        assertThrows(NullPointerException.class, () -> new DamageRequest(
                UUID.randomUUID(), null, null, null, TARGET, DamageType.PHYSICAL, 1.0,
                null, Map.of(), null));

        assertThrows(IllegalArgumentException.class, () -> request(Double.NaN, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> request(Double.POSITIVE_INFINITY, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> request(Double.NEGATIVE_INFINITY, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> request(-0.001, Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> request(DamageRequest.MAX_BASE_AMOUNT + 0.1, Map.of()));
        assertTrue(request(0.0, Map.of()).baseAmount() == 0.0);
        assertTrue(request(DamageRequest.MAX_BASE_AMOUNT, Map.of()).baseAmount()
                == DamageRequest.MAX_BASE_AMOUNT);
    }

    @Test
    void damageRequestValidatesIdentifiersAndContextBounds() {
        assertThrows(IllegalArgumentException.class, () -> new DamageRequest(
                UUID.randomUUID(), null, null, "Bad Module", TARGET, DamageType.FIRE, 1.0,
                null, Map.of(), DamageMitigationMode.PAPER_VANILLA));
        assertThrows(IllegalArgumentException.class, () -> new DamageRequest(
                UUID.randomUUID(), null, null, "nexus", TARGET, DamageType.FIRE, 1.0,
                null, Map.of(), DamageMitigationMode.PAPER_VANILLA));
        assertThrows(IllegalArgumentException.class, () -> new DamageRequest(
                UUID.randomUUID(), null, null, null, TARGET, DamageType.FIRE, 1.0,
                "Bad Profile", Map.of(), DamageMitigationMode.PAPER_VANILLA));

        Map<String, Double> tooMany = new HashMap<>();
        for (int index = 0; index <= DamageRequest.MAX_CONTEXT_ENTRIES; index++) {
            tooMany.put("k" + index, 1.0);
        }
        IllegalArgumentException sizeError =
                assertThrows(IllegalArgumentException.class, () -> request(1.0, tooMany));
        assertTrue(sizeError.getMessage().contains("context exceeds"));

        assertThrows(IllegalArgumentException.class, () -> request(1.0, Map.of("BadKey", 1.0)));
        Map<String, Double> nullValue = new HashMap<>();
        nullValue.put("power", null);
        assertThrows(IllegalArgumentException.class, () -> request(1.0, nullValue));
        assertThrows(IllegalArgumentException.class, () -> request(1.0, Map.of("power", Double.NaN)));
        assertThrows(IllegalArgumentException.class,
                () -> request(1.0, Map.of("power", Double.POSITIVE_INFINITY)));
        assertThrows(IllegalArgumentException.class,
                () -> request(1.0, Map.of("power", DamageRequest.MAX_CONTEXT_VALUE + 1.0)));
    }

    @Test
    void damageRequestCopiesContextAndAppliesDefaults() {
        Map<String, Double> mutable = new HashMap<>();
        mutable.put("power", 2.5);
        DamageRequest request = new DamageRequest(
                UUID.randomUUID(), ACTOR, ENTITY, "example:skill", TARGET, DamageType.FIRE, 5.0,
                null, mutable, DamageMitigationMode.NEXUS_CUSTOM);
        mutable.put("power", 99.0);
        mutable.put("other", 1.0);
        assertEquals(Map.of("power", 2.5), request.context());
        assertEquals(DamageRequest.DEFAULT_PROFILE_ID, request.profileId());
        assertEquals(ACTOR, request.sourceActorId());
        assertEquals(ENTITY, request.sourceEntityId());
        assertEquals("example:skill", request.sourceModule());
        assertThrows(UnsupportedOperationException.class,
                () -> request.context().put("new", 1.0));

        DamageRequest generated = DamageRequest.simple(TARGET, DamageType.TRUE, 7.0);
        assertNotNull(generated.requestId());
        assertEquals(DamageRequest.DEFAULT_PROFILE_ID, generated.profileId());
        assertEquals(DamageMitigationMode.PAPER_VANILLA, generated.mitigationMode());
        assertEquals(Map.of(), generated.context());
        assertTrue(generated.sourceActorId() == null && generated.sourceEntityId() == null);
    }

    @Test
    void damageLimitsValidateBoundsAndComputeEffectiveCap() {
        DamageLimits limits = new DamageLimits(100.0, Map.of(
                DamageType.FIRE, 20.0,
                DamageType.PHYSICAL, 500.0,
                DamageType.TRUE, 30.0));
        assertEquals(20.0, limits.capFor(DamageType.FIRE));
        assertEquals(100.0, limits.capFor(DamageType.PHYSICAL));
        assertEquals(100.0, limits.capFor(DamageType.ICE));
        assertEquals(30.0, limits.capFor(DamageType.TRUE));
        assertEquals(DamageRequest.MAX_BASE_AMOUNT, DamageLimits.defaults().capFor(DamageType.FIRE));

        assertThrows(IllegalArgumentException.class, () -> new DamageLimits(-1.0, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new DamageLimits(Double.NaN, Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageLimits(DamageLimits.MAX_CAP + 1.0, Map.of()));
        assertThrows(NullPointerException.class, () -> new DamageLimits(1.0, null));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageLimits(1.0, Map.of(DamageType.FIRE, -1.0)));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageLimits(1.0, Map.of(DamageType.FIRE, Double.POSITIVE_INFINITY)));
    }

    @Test
    void damageProfileValidatesArmorResistanceAndCaps() {
        DamageProfile profile = new DamageProfile(
                "nexus:armored",
                20.0,
                Map.of(DamageType.PHYSICAL, 0.5, DamageType.FIRE, 0.25),
                new DamageLimits(500.0, Map.of(DamageType.FIRE, 100.0)));
        assertEquals(0.5, profile.resistance(DamageType.PHYSICAL));
        assertEquals(0.25, profile.resistance(DamageType.FIRE));
        assertEquals(0.0, profile.resistance(DamageType.ICE));
        assertEquals(DamageProfile.DEFAULT_ID, DamageProfile.DEFAULT.id());
        assertEquals(0.0, DamageProfile.DEFAULT.armor());
        assertTrue(DamageProfile.DEFAULT.resistances().isEmpty());

        assertThrows(IllegalArgumentException.class,
                () -> new DamageProfile("Bad", 0.0, Map.of(), DamageLimits.defaults()));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageProfile("nexus:test", -1.0, Map.of(), DamageLimits.defaults()));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageProfile("nexus:test", Double.NaN, Map.of(), DamageLimits.defaults()));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageProfile("nexus:test", DamageProfile.MAX_ARMOR + 1.0, Map.of(),
                        DamageLimits.defaults()));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageProfile("nexus:test", 0.0, Map.of(DamageType.TRUE, 0.2),
                        DamageLimits.defaults()));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageProfile("nexus:test", 0.0, Map.of(DamageType.FIRE, 1.1),
                        DamageLimits.defaults()));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageProfile("nexus:test", 0.0, Map.of(DamageType.FIRE, -0.1),
                        DamageLimits.defaults()));
        assertThrows(IllegalArgumentException.class,
                () -> new DamageProfile("nexus:test", 0.0, Map.of(DamageType.FIRE, Double.NaN),
                        DamageLimits.defaults()));
        assertThrows(NullPointerException.class,
                () -> new DamageProfile("nexus:test", 0.0, Map.of(), null));
        assertThrows(UnsupportedOperationException.class,
                () -> profile.resistances().put(DamageType.ICE, 0.1));
    }

    @Test
    void damageModifierValidatesScopeAndOperationValues() {
        DamageModifier global = DamageModifier.global(
                "nexus:power", 10, DamageModifier.Operation.ADDITIVE, 5.0);
        assertEquals(DamageModifier.Scope.GLOBAL, global.scope());
        assertTrue(global.scopeKey() == null);
        assertEquals(5.0, global.value().evaluate(request(1.0, Map.of())));

        DamageModifier source = DamageModifier.source(
                "nexus:source", 0, ACTOR, DamageModifier.Operation.MULTIPLICATIVE, 50.0);
        assertEquals(ACTOR.toString(), source.scopeKey());
        DamageModifier target = DamageModifier.target(
                "nexus:target", 0, TARGET, DamageModifier.Operation.MITIGATION, 0.25);
        assertEquals(TARGET.toString(), target.scopeKey());
        DamageModifier type = DamageModifier.damageType(
                "nexus:fire", 0, DamageType.FIRE, DamageModifier.Operation.ADDITIVE, 1.0);
        assertEquals("FIRE", type.scopeKey());

        DamageModifier dynamic = new DamageModifier(
                "nexus:dynamic", 0, DamageModifier.Scope.GLOBAL, null,
                DamageModifier.Operation.ADDITIVE, request -> request.baseAmount() * 2.0);
        assertEquals(10.0, dynamic.value().evaluate(request(5.0, Map.of())));

        assertThrows(IllegalArgumentException.class, () -> DamageModifier.global(
                "Bad ID", 0, DamageModifier.Operation.ADDITIVE, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new DamageModifier(
                "nexus:bad", 0, DamageModifier.Scope.GLOBAL, ACTOR.toString(),
                DamageModifier.Operation.ADDITIVE, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new DamageModifier(
                "nexus:bad", 0, DamageModifier.Scope.SOURCE, null,
                DamageModifier.Operation.ADDITIVE, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new DamageModifier(
                "nexus:bad", 0, DamageModifier.Scope.TARGET, "not-a-uuid",
                DamageModifier.Operation.ADDITIVE, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new DamageModifier(
                "nexus:bad", 0, DamageModifier.Scope.SOURCE, "00000000000000000000000000000001",
                DamageModifier.Operation.ADDITIVE, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new DamageModifier(
                "nexus:bad", 0, DamageModifier.Scope.DAMAGE_TYPE, "bad type",
                DamageModifier.Operation.ADDITIVE, 1.0));
        assertThrows(NullPointerException.class, () -> new DamageModifier(
                "nexus:bad", 0, null, null, DamageModifier.Operation.ADDITIVE, 1.0));
        assertThrows(NullPointerException.class, () -> new DamageModifier(
                "nexus:bad", 0, DamageModifier.Scope.GLOBAL, null, null, 1.0));
        assertThrows(NullPointerException.class, () -> new DamageModifier(
                "nexus:bad", 0, DamageModifier.Scope.GLOBAL, null,
                DamageModifier.Operation.ADDITIVE, (io.github.zuyanh445.nexus.api.combat.ModifierValue) null));

        assertThrows(IllegalArgumentException.class, () -> DamageModifier.global(
                "nexus:nan", 0, DamageModifier.Operation.ADDITIVE, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> DamageModifier.global(
                "nexus:inf", 0, DamageModifier.Operation.ADDITIVE, Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> DamageModifier.global(
                "nexus:big", 0, DamageModifier.Operation.ADDITIVE,
                DamageModifier.MAX_ADDITIVE_VALUE + 1.0));
        assertThrows(IllegalArgumentException.class, () -> DamageModifier.global(
                "nexus:mult-high", 0, DamageModifier.Operation.MULTIPLICATIVE, 100.1));
        assertThrows(IllegalArgumentException.class, () -> DamageModifier.global(
                "nexus:mult-low", 0, DamageModifier.Operation.MULTIPLICATIVE, -100.1));
        assertThrows(IllegalArgumentException.class, () -> DamageModifier.global(
                "nexus:mit-low", 0, DamageModifier.Operation.MITIGATION, -0.01));
        assertThrows(IllegalArgumentException.class, () -> DamageModifier.global(
                "nexus:mit-high", 0, DamageModifier.Operation.MITIGATION, 1.01));
    }

    @Test
    void calculationsResultsAndEventsValidateImmutableContracts() {
        DamageRequest request = request(10.0, Map.of());
        DamageCalculation rejected = DamageCalculation.rejected(10.0, "Unknown profile");
        assertEquals(DamageCalculation.Status.REJECTED, rejected.status());
        assertFalse(rejected.valid());
        assertEquals(10.0, rejected.requestedAmount());
        assertEquals("Unknown profile", rejected.reason());
        assertThrows(IllegalArgumentException.class, () -> DamageCalculation.rejected(10.0, " "));

        List<DamageTraceEntry> trace = new ArrayList<>();
        trace.add(new DamageTraceEntry(
                "nexus:power", 1, DamageModifier.Operation.ADDITIVE, DamageModifier.Scope.GLOBAL, 2.0));
        DamageCalculation calculation = new DamageCalculation(
                DamageCalculation.Status.CALCULATED,
                10.0, 12.0, 12.0, 12.0, 12.0, trace, "");
        trace.clear();
        assertEquals(1, calculation.trace().size());
        assertTrue(calculation.valid());
        assertThrows(IllegalArgumentException.class, () -> new DamageCalculation(
                DamageCalculation.Status.CALCULATED,
                10.0, 12.0, 12.0, 12.0, 12.0, List.of(), "should be empty"));
        assertThrows(IllegalArgumentException.class, () -> new DamageCalculation(
                DamageCalculation.Status.CALCULATED,
                Double.NaN, 0, 0, 0, 0, List.of(), ""));
        assertThrows(IllegalArgumentException.class, () -> new DamageCalculation(
                DamageCalculation.Status.CALCULATED,
                -1.0, 0, 0, 0, 0, List.of(), ""));

        DamageResult applied = new DamageResult(
                DamageResult.Status.APPLIED, request, calculation, 8.0, 6.0, "");
        assertTrue(applied.applied());
        assertEquals(request, applied.request());
        assertEquals(calculation, applied.calculation());
        assertThrows(IllegalArgumentException.class, () -> new DamageResult(
                DamageResult.Status.APPLIED, request, calculation, -1.0, null, ""));
        assertThrows(IllegalArgumentException.class, () -> new DamageResult(
                DamageResult.Status.APPLIED, request, calculation, Double.NaN, null, ""));
        assertThrows(IllegalArgumentException.class, () -> new DamageResult(
                DamageResult.Status.APPLIED, request, calculation, null, Double.POSITIVE_INFINITY, ""));
        assertThrows(NullPointerException.class, () -> new DamageResult(
                null, request, calculation, null, null, ""));
        assertThrows(NullPointerException.class, () -> new DamageResult(
                DamageResult.Status.FAILED, null, calculation, null, null, ""));
        assertThrows(NullPointerException.class, () -> new DamageResult(
                DamageResult.Status.FAILED, request, null, null, null, ""));

        ProfileReloadResult success = new ProfileReloadResult(true, 2, List.of());
        assertTrue(success.success());
        assertThrows(IllegalArgumentException.class, () -> new ProfileReloadResult(true, 1, List.of("err")));
        assertThrows(IllegalArgumentException.class, () -> new ProfileReloadResult(false, 1, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new ProfileReloadResult(true, -1, List.of()));

        DamageCalculationEvent calculationEvent = new DamageCalculationEvent(request, calculation);
        DamageAppliedEvent appliedEvent = new DamageAppliedEvent(applied);
        assertEquals(calculation, calculationEvent.calculation());
        assertEquals(applied, appliedEvent.result());
        assertThrows(NullPointerException.class, () -> new DamageCalculationEvent(null, calculation));
        assertThrows(NullPointerException.class, () -> new DamageAppliedEvent(null));
    }

    @Test
    void legacyConstructorsDefaultToNoPenetrationAndDisabledCritical() {
        DamageProfile legacyProfile = new DamageProfile(
                "nexus:legacy", 5.0, Map.of(DamageType.FIRE, 0.25), DamageLimits.defaults());
        assertEquals(CriticalStrike.DISABLED, legacyProfile.critical());
        assertFalse(legacyProfile.critical().enabled());

        DamageRequest legacyRequest = new DamageRequest(
                UUID.randomUUID(), null, null, null, TARGET, DamageType.PHYSICAL, 10.0,
                null, Map.of(), DamageMitigationMode.PAPER_VANILLA);
        assertEquals(Penetration.NONE, legacyRequest.penetration());
        assertTrue(legacyRequest.critical() == null, "legacy requests inherit profile critical");

        DamageRequest withPenetration = new DamageRequest(
                UUID.randomUUID(), null, null, null, TARGET, DamageType.FIRE, 10.0,
                null, Map.of(), DamageMitigationMode.NEXUS_CUSTOM, Penetration.of(2.0, 0.1));
        assertEquals(new Penetration(2.0, 0.1), withPenetration.penetration());
        assertTrue(withPenetration.critical() == null);

        CriticalStrike crit = CriticalStrike.enabled(0.25, 2.0);
        DamageRequest fullRequest = new DamageRequest(
                UUID.randomUUID(), null, null, null, TARGET, DamageType.FIRE, 10.0,
                "nexus:legacy", Map.of(), DamageMitigationMode.PAPER_VANILLA,
                Penetration.of(3.0, 0.2), crit);
        assertEquals(new Penetration(3.0, 0.2), fullRequest.penetration());
        assertEquals(crit, fullRequest.critical());

        DamageRequest generated = DamageRequest.simple(
                TARGET, DamageType.PHYSICAL, 5.0, DamageMitigationMode.PAPER_VANILLA,
                Penetration.of(1.0, 0.5), crit);
        assertEquals(Penetration.of(1.0, 0.5), generated.penetration());
        assertEquals(crit, generated.critical());
        assertEquals(Penetration.NONE, DamageRequest.simple(
                TARGET, DamageType.PHYSICAL, 5.0).penetration());
    }

    @Test
    void criticalStrikeAndResultContractsValidateBoundsAndConsistency() {
        assertEquals(CriticalStrike.DISABLED, CriticalStrike.disabled());
        assertFalse(CriticalStrike.disabled().enabled());
        assertEquals(0.0, CriticalStrike.disabled().chance());
        assertEquals(1.0, CriticalStrike.disabled().multiplier());
        assertEquals(new CriticalStrike(true, 0.0, 1.0), CriticalStrike.enabled(0.0, 1.0));
        assertEquals(new CriticalStrike(true, 1.0, 10.0), CriticalStrike.enabled(1.0, 10.0));
        assertFalse(new CriticalStrike(false, 0.5, 2.0).enabled());

        double[] invalidChances = {
                Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
                -0.0001, 1.0001
        };
        for (double chance : invalidChances) {
            assertThrows(IllegalArgumentException.class,
                    () -> new CriticalStrike(true, chance, 2.0));
            assertThrows(IllegalArgumentException.class,
                    () -> new CriticalStrike(false, chance, 2.0));
        }
        double[] invalidMultipliers = {
                Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
                0.9999, 10.0001
        };
        for (double multiplier : invalidMultipliers) {
            assertThrows(IllegalArgumentException.class,
                    () -> new CriticalStrike(true, 0.5, multiplier));
            assertThrows(IllegalArgumentException.class,
                    () -> new CriticalStrike(false, 0.5, multiplier));
        }

        assertEquals(CriticalStrikeResult.DISABLED,
                new CriticalStrikeResult(false, false, 0.0, 1.0, null));
        CriticalStrikeResult triggered =
                new CriticalStrikeResult(true, true, 0.5, 2.0, 0.25);
        assertTrue(triggered.enabled());
        assertTrue(triggered.triggered());
        assertEquals(0.25, triggered.roll());
        CriticalStrikeResult notTriggered =
                new CriticalStrikeResult(true, false, 0.5, 2.0, 0.5);
        assertFalse(notTriggered.triggered());
        CriticalStrikeResult disabledWithConfig =
                new CriticalStrikeResult(false, false, 0.5, 2.0, null);
        assertEquals(0.5, disabledWithConfig.chance());
        assertThrows(NullPointerException.class,
                () -> new CriticalStrikeResult(true, false, 0.5, 2.0, null));
        assertThrows(IllegalArgumentException.class,
                () -> new CriticalStrikeResult(true, false, 0.5, 2.0, 0.25));
        assertThrows(IllegalArgumentException.class,
                () -> new CriticalStrikeResult(true, true, 0.5, 2.0, 0.75));
        assertThrows(IllegalArgumentException.class,
                () -> new CriticalStrikeResult(false, true, 0.5, 2.0, null));
        assertThrows(IllegalArgumentException.class,
                () -> new CriticalStrikeResult(false, false, 0.5, 2.0, 0.25));
        assertThrows(IllegalArgumentException.class,
                () -> new CriticalStrikeResult(true, false, 0.5, 2.0, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new CriticalStrikeResult(true, false, 0.5, 2.0, -0.01));
        assertThrows(IllegalArgumentException.class,
                () -> new CriticalStrikeResult(true, false, 0.5, 2.0, Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> new CriticalStrikeResult(true, false, 1.1, 2.0, 0.5));
        assertThrows(IllegalArgumentException.class,
                () -> new CriticalStrikeResult(false, false, 0.5, 0.9, null));

        DamageProfile criticalProfile = new DamageProfile(
                "nexus:critical", 0.0, Map.of(), DamageLimits.defaults(),
                CriticalStrike.enabled(0.25, 2.0));
        assertTrue(criticalProfile.critical().enabled());
        assertThrows(NullPointerException.class, () -> new DamageProfile(
                "nexus:critical", 0.0, Map.of(), DamageLimits.defaults(), null));
    }

    @Test
    void newCalculationContractKeepsLegacyConstructorAndValidatesDiagnostics() {
        DamageCalculation legacy = new DamageCalculation(
                DamageCalculation.Status.CALCULATED,
                10.0, 12.0, 12.0, 9.0, 9.0, List.of(), "");
        assertEquals(12.0, legacy.afterCritical(), 1.0e-9);
        assertEquals(CriticalStrikeResult.DISABLED, legacy.critical());
        assertEquals(0.0, legacy.effectiveArmor(), 1.0e-9);
        assertEquals(0.0, legacy.effectiveResistance(), 1.0e-9);
        assertEquals(9.0, legacy.afterMitigation(), 1.0e-9);
        assertEquals(9.0, legacy.finalAmount(), 1.0e-9);

        CriticalStrikeResult critical = new CriticalStrikeResult(true, true, 1.0, 2.0, 0.0);
        DamageCalculation full = new DamageCalculation(
                DamageCalculation.Status.CALCULATED,
                10.0, 12.0, 12.0, 24.0, critical, 5.0, 0.25, 20.0, 20.0, List.of(), "");
        assertEquals(24.0, full.afterCritical(), 1.0e-9);
        assertEquals(critical, full.critical());
        assertEquals(5.0, full.effectiveArmor(), 1.0e-9);
        assertEquals(0.25, full.effectiveResistance(), 1.0e-9);
        assertEquals(20.0, full.finalAmount(), 1.0e-9);

        assertThrows(NullPointerException.class, () -> new DamageCalculation(
                DamageCalculation.Status.CALCULATED,
                10.0, 12.0, 12.0, 24.0, null, 0.0, 0.0, 20.0, 20.0, List.of(), ""));
        assertThrows(IllegalArgumentException.class, () -> new DamageCalculation(
                DamageCalculation.Status.CALCULATED,
                10.0, 12.0, 12.0, Double.NaN, critical, 0.0, 0.0, 20.0, 20.0, List.of(), ""));
        assertThrows(IllegalArgumentException.class, () -> new DamageCalculation(
                DamageCalculation.Status.CALCULATED,
                10.0, 12.0, 12.0, 24.0, critical, -1.0, 0.0, 20.0, 20.0, List.of(), ""));
        assertThrows(IllegalArgumentException.class, () -> new DamageCalculation(
                DamageCalculation.Status.CALCULATED,
                10.0, 12.0, 12.0, 24.0, critical, 0.0, 1.1, 20.0, 20.0, List.of(), ""));
        assertThrows(IllegalArgumentException.class, () -> new DamageCalculation(
                DamageCalculation.Status.CALCULATED,
                10.0, 12.0, 12.0, 24.0, critical, 0.0, Double.NaN, 20.0, 20.0, List.of(), ""));
    }
}
