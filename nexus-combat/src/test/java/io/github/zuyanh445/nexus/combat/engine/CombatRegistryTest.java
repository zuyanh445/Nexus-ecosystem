package io.github.zuyanh445.nexus.combat.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.combat.CombatRegistration;
import io.github.zuyanh445.nexus.api.combat.DamageMitigationMode;
import io.github.zuyanh445.nexus.api.combat.DamageModifier;
import io.github.zuyanh445.nexus.api.combat.DamageRequest;
import io.github.zuyanh445.nexus.api.combat.DamageType;
import io.github.zuyanh445.nexus.combat.support.EngineFixture;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CombatRegistryTest {

    private static final UUID TARGET = UUID.fromString("00000000-0000-0000-0000-000000000011");

    private static DamageRequest request(DamageType type) {
        return new DamageRequest(
                UUID.randomUUID(), null, null, null, TARGET, type, 10.0,
                DamageRequest.DEFAULT_PROFILE_ID, Map.of(), DamageMitigationMode.PAPER_VANILLA);
    }

    private static CombatLimits limitsWith(int maxModifiers, int maxDamageTypes) {
        CombatLimits defaults = CombatLimits.defaults();
        return new CombatLimits(
                maxModifiers,
                maxDamageTypes,
                defaults.maxProfiles(),
                defaults.maxPendingApplications(),
                defaults.maxProfileFiles(),
                defaults.maxProfileFileBytes(),
                defaults.maxProfileCodePoints(),
                defaults.maxProfileAliases(),
                defaults.maxQueuedProfileTasks());
    }

    @Test
    void builtInDamageTypesAreAlwaysAvailableInStableOrder() {
        try (EngineFixture fixture = new EngineFixture()) {
            assertEquals(
                    List.of("PHYSICAL", "FIRE", "ICE", "LIGHTNING", "POISON", "ARCANE", "TRUE"),
                    fixture.engine.damageTypes().stream().map(DamageType::id).toList());
            assertThrows(UnsupportedOperationException.class,
                    () -> fixture.engine.damageTypes().add(DamageType.FIRE));
            assertEquals(DamageType.PHYSICAL, fixture.engine.damageTypes().getFirst());
        }
    }

    @Test
    void customDamageTypeRegistrationIsBoundedAndCloseable() {
        try (EngineFixture fixture = new EngineFixture(limitsWith(16, 8))) {
            DamageType first = new DamageType("example:void");
            DamageType second = new DamageType("example:spirit");
            CombatRegistration firstHandle = fixture.engine.registerDamageType(first);
            assertTrue(fixture.engine.damageTypes().contains(first));
            assertThrows(IllegalStateException.class,
                    () -> fixture.engine.registerDamageType(first));
            assertThrows(IllegalStateException.class,
                    () -> fixture.engine.registerDamageType(DamageType.FIRE));

            assertThrows(IllegalStateException.class,
                    () -> fixture.engine.registerDamageType(second));
            assertTrue(fixture.engine.calculate(request(first)).valid());

            firstHandle.close();
            firstHandle.close();
            assertFalse(fixture.engine.damageTypes().contains(first));
            assertFalse(fixture.engine.calculate(request(first)).valid());
            assertTrue(fixture.engine.calculate(request(first)).reason().contains("Unsupported damage type"));

            CombatRegistration secondHandle = fixture.engine.registerDamageType(second);
            assertTrue(fixture.engine.damageTypes().contains(second));
            secondHandle.close();
            CombatRegistration firstAgain = fixture.engine.registerDamageType(first);
            firstAgain.close();
        }
    }

    @Test
    void customDamageTypesSortAfterBuiltIns() {
        try (EngineFixture fixture = new EngineFixture()) {
            DamageType zeta = new DamageType("example:zeta");
            DamageType alpha = new DamageType("example:alpha");
            CombatRegistration zetaHandle = fixture.engine.registerDamageType(zeta);
            CombatRegistration alphaHandle = fixture.engine.registerDamageType(alpha);
            try {
                List<String> ids = fixture.engine.damageTypes().stream().map(DamageType::id).toList();
                assertEquals(
                        List.of("PHYSICAL", "FIRE", "ICE", "LIGHTNING", "POISON", "ARCANE", "TRUE",
                                "example:alpha", "example:zeta"),
                        ids);
            } finally {
                zetaHandle.close();
                alphaHandle.close();
            }
        }
    }

    @Test
    void unsupportedCustomTypeRequestIsRejectedUntilRegistered() {
        try (EngineFixture fixture = new EngineFixture()) {
            DamageType custom = new DamageType("example:void");
            var before = fixture.engine.calculate(request(custom));
            assertFalse(before.valid());
            assertTrue(before.reason().contains("Unsupported damage type: example:void"));

            CombatRegistration handle = fixture.engine.registerDamageType(custom);
            try {
                var after = fixture.engine.calculate(request(custom));
                assertTrue(after.valid());
                assertEquals(10.0, after.finalAmount());
            } finally {
                handle.close();
            }
            assertFalse(fixture.engine.calculate(request(custom)).valid());
        }
    }

    @Test
    void modifierRegistrationRejectsDuplicatesAndUnregistersOnlyOwnHandle() {
        try (EngineFixture fixture = new EngineFixture()) {
            DamageModifier first = DamageModifier.global(
                    "example:first", 0, DamageModifier.Operation.ADDITIVE, 1.0);
            DamageModifier second = DamageModifier.global(
                    "example:second", 0, DamageModifier.Operation.ADDITIVE, 2.0);
            CombatRegistration firstHandle = fixture.engine.registerModifier(first);
            CombatRegistration secondHandle = fixture.engine.registerModifier(second);
            try {
                assertThrows(IllegalStateException.class,
                        () -> fixture.engine.registerModifier(DamageModifier.global(
                                "example:first", 5, DamageModifier.Operation.ADDITIVE, 9.0)));
                assertEquals(13.0, fixture.engine.calculate(request(DamageType.PHYSICAL)).finalAmount());

                firstHandle.close();
                firstHandle.close();
                assertEquals(12.0, fixture.engine.calculate(request(DamageType.PHYSICAL)).finalAmount());

                CombatRegistration replacement = fixture.engine.registerModifier(DamageModifier.global(
                        "example:first", 0, DamageModifier.Operation.ADDITIVE, 3.0));
                replacement.close();
                assertEquals(12.0, fixture.engine.calculate(request(DamageType.PHYSICAL)).finalAmount());
            } finally {
                firstHandle.close();
                secondHandle.close();
            }
            assertEquals(10.0, fixture.engine.calculate(request(DamageType.PHYSICAL)).finalAmount());
        }
    }

    @Test
    void modifierCountIsBoundedAndCloseReleasesCapacity() {
        try (EngineFixture fixture = new EngineFixture(limitsWith(2, 64))) {
            CombatRegistration one = fixture.engine.registerModifier(DamageModifier.global(
                    "example:one", 0, DamageModifier.Operation.ADDITIVE, 1.0));
            CombatRegistration two = fixture.engine.registerModifier(DamageModifier.global(
                    "example:two", 0, DamageModifier.Operation.ADDITIVE, 2.0));
            try {
                IllegalStateException error = assertThrows(IllegalStateException.class,
                        () -> fixture.engine.registerModifier(DamageModifier.global(
                                "example:three", 0, DamageModifier.Operation.ADDITIVE, 3.0)));
                assertTrue(error.getMessage().contains("Modifier limit reached (maximum 2)"));
                one.close();
                CombatRegistration three = fixture.engine.registerModifier(DamageModifier.global(
                        "example:three", 0, DamageModifier.Operation.ADDITIVE, 3.0));
                assertEquals(15.0, fixture.engine.calculate(request(DamageType.PHYSICAL)).finalAmount());
                three.close();
            } finally {
                one.close();
                two.close();
            }
        }
    }

    @Test
    void damageTypeScopeRequiresRegisteredDamageType() {
        try (EngineFixture fixture = new EngineFixture()) {
            DamageType custom = new DamageType("example:void");
            DamageModifier modifier = DamageModifier.damageType(
                    "example:void-bonus", 0, custom, DamageModifier.Operation.ADDITIVE, 4.0);
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> fixture.engine.registerModifier(modifier));
            assertTrue(error.getMessage().contains("unregistered damage type"));

            CombatRegistration typeHandle = fixture.engine.registerDamageType(custom);
            CombatRegistration modifierHandle = fixture.engine.registerModifier(modifier);
            try {
                assertEquals(14.0, fixture.engine.calculate(request(custom)).finalAmount());
            } finally {
                modifierHandle.close();
                typeHandle.close();
            }
        }
    }

    @Test
    void closedEngineRejectsNewRegistrationsAndClearsCustomState() {
        EngineFixture fixture = new EngineFixture();
        CombatRegistration typeHandle = fixture.engine.registerDamageType(new DamageType("example:void"));
        CombatRegistration modifierHandle = fixture.engine.registerModifier(DamageModifier.global(
                "example:mod", 0, DamageModifier.Operation.ADDITIVE, 5.0));
        fixture.close();
        assertThrows(IllegalStateException.class,
                () -> fixture.engine.registerDamageType(new DamageType("example:other")));
        assertThrows(IllegalStateException.class,
                () -> fixture.engine.registerModifier(DamageModifier.global(
                        "example:other", 0, DamageModifier.Operation.ADDITIVE, 1.0)));
        assertFalse(fixture.engine.damageTypes().contains(new DamageType("example:void")));
        typeHandle.close();
        modifierHandle.close();
        fixture.close();
    }
}
