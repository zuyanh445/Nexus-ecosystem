package io.github.zuyanh445.nexus.combat.engine;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.combat.DamageCalculation;
import io.github.zuyanh445.nexus.api.combat.DamageMitigationMode;
import io.github.zuyanh445.nexus.api.combat.DamageProfile;
import io.github.zuyanh445.nexus.api.combat.DamageRequest;
import io.github.zuyanh445.nexus.api.combat.DamageType;
import io.github.zuyanh445.nexus.api.combat.ProfileReloadResult;
import io.github.zuyanh445.nexus.combat.support.EngineFixture;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CombatProfileReloadTest {

    private static final UUID TARGET = UUID.fromString("00000000-0000-0000-0000-000000000201");

    @TempDir
    Path tempDir;

    private static String profileYaml(String armor, String fireResistance) {
        return """
                schema-version: 1
                id: nexus:staging
                armor: %s
                resistances:
                  fire: %s
                """.formatted(armor, fireResistance);
    }

    private static DamageRequest request(String profileId) {
        return new DamageRequest(
                UUID.randomUUID(), null, null, null, TARGET, DamageType.FIRE, 100.0,
                profileId, Map.of(), DamageMitigationMode.NEXUS_CUSTOM);
    }

    @Test
    void startLoadsProfilesAndPublishesImmutableSnapshot() throws Exception {
        Path dir = tempDir.resolve("profiles");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("staging.yml"), profileYaml("10.0", "0.25"));
        try (EngineFixture fixture = new EngineFixture()) {
            ProfileReloadResult initial = fixture.engine.start(dir).get(5, SECONDS);
            assertTrue(initial.success(), () -> "errors: " + initial.errors());
            assertEquals(2, initial.profileCount());
            assertEquals(2, fixture.engine.profiles().size());
            DamageProfile profile = fixture.engine.profile("nexus:staging").orElseThrow();
            assertEquals(10.0, profile.armor());
            assertEquals(0.25, profile.resistance(DamageType.FIRE));
            // (100 - 10) * (1 - 0.25) = 67.5
            DamageCalculation calculation = fixture.engine.calculate(request("nexus:staging"));
            assertTrue(calculation.valid());
            assertEquals(67.5, calculation.finalAmount(), 1.0e-9);
            assertThrows(IllegalStateException.class, () -> fixture.engine.start(dir));
        }
    }

    @Test
    void failedReloadPreservesLastKnownGoodSnapshot() throws Exception {
        Path dir = tempDir.resolve("profiles");
        Files.createDirectories(dir);
        Path profileFile = dir.resolve("staging.yml");
        Files.writeString(profileFile, profileYaml("10.0", "0.25"));
        try (EngineFixture fixture = new EngineFixture()) {
            assertTrue(fixture.engine.start(dir).get(5, SECONDS).success());
            Map<String, DamageProfile> before = fixture.engine.profiles();
            DamageProfile profileBefore = fixture.engine.profile("nexus:staging").orElseThrow();

            Files.writeString(profileFile, """
                    schema-version: 1
                    id: nexus:staging
                    armor: 9999999.0
                    unknown: true
                    """);
            ProfileReloadResult failed = fixture.engine.reloadProfiles().get(5, SECONDS);
            assertFalse(failed.success());
            assertEquals(2, failed.profileCount());
            assertFalse(failed.errors().isEmpty());
            assertTrue(String.join("\n", failed.errors()).contains("armor"));
            assertTrue(String.join("\n", failed.errors()).contains("unknown field"));
            assertSame(before, fixture.engine.profiles());
            assertEquals(profileBefore, fixture.engine.profile("nexus:staging").orElseThrow());
            assertEquals(67.5, fixture.engine.calculate(request("nexus:staging")).finalAmount(), 1.0e-9);
            assertEquals(2, fixture.engine.profiles().size());
        }
    }

    @Test
    void successfulReloadPublishesNewSnapshotAtomically() throws Exception {
        Path dir = tempDir.resolve("profiles");
        Files.createDirectories(dir);
        Path profileFile = dir.resolve("staging.yml");
        Files.writeString(profileFile, profileYaml("10.0", "0.25"));
        try (EngineFixture fixture = new EngineFixture()) {
            assertTrue(fixture.engine.start(dir).get(5, SECONDS).success());
            Map<String, DamageProfile> before = fixture.engine.profiles();

            Files.writeString(profileFile, profileYaml("20.0", "0.5"));
            ProfileReloadResult reloaded = fixture.engine.reloadProfiles().get(5, SECONDS);
            assertTrue(reloaded.success(), () -> "errors: " + reloaded.errors());
            assertEquals(2, reloaded.profileCount());
            Map<String, DamageProfile> after = fixture.engine.profiles();
            assertNotSame(before, after);
            assertEquals(10.0, before.get("nexus:staging").armor());
            assertEquals(20.0, after.get("nexus:staging").armor());
            // (100 - 20) * (1 - 0.5) = 40
            assertEquals(40.0, fixture.engine.calculate(request("nexus:staging")).finalAmount(), 1.0e-9);
        }
    }

    @Test
    void initialLoadFailureKeepsBuiltInDefault() throws Exception {
        Path dir = tempDir.resolve("profiles");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("broken.yml"), "schema-version: 1\nid: Bad ID\narmor: -1\n");
        try (EngineFixture fixture = new EngineFixture()) {
            ProfileReloadResult initial = fixture.engine.start(dir).get(5, SECONDS);
            assertFalse(initial.success());
            assertEquals(1, initial.profileCount());
            assertTrue(fixture.engine.profiles().containsKey(DamageProfile.DEFAULT_ID));
            DamageCalculation calculation = fixture.engine.calculate(
                    DamageRequest.simple(TARGET, DamageType.PHYSICAL, 10.0));
            assertTrue(calculation.valid());
            assertEquals(10.0, calculation.finalAmount(), 1.0e-9);
        }
    }

    @Test
    void reloadBeforeStartAndAfterCloseFailExplicitly() throws Exception {
        Path dir = tempDir.resolve("profiles");
        try (EngineFixture fixture = new EngineFixture()) {
            ExecutionException notStarted = assertThrows(ExecutionException.class,
                    () -> fixture.engine.reloadProfiles().get(2, SECONDS));
            assertTrue(notStarted.getCause() instanceof IllegalStateException);
            assertTrue(notStarted.getCause().getMessage().contains("has not started"));
            assertTrue(fixture.engine.start(dir).get(5, SECONDS).success());
            fixture.engine.close();
            ExecutionException disabled = assertThrows(ExecutionException.class,
                    () -> fixture.engine.reloadProfiles().get(2, SECONDS));
            assertTrue(disabled.getCause() instanceof IllegalStateException);
            assertTrue(disabled.getCause().getMessage().contains("disabled"));
            assertThrows(IllegalStateException.class, () -> fixture.engine.start(dir));
        }
    }

    @Test
    void criticalProfileReloadIsAtomicAndPreservesLastKnownGood() throws Exception {
        Path dir = tempDir.resolve("profiles");
        Files.createDirectories(dir);
        Path profileFile = dir.resolve("staging.yml");
        Files.writeString(profileFile, """
                schema-version: 1
                id: nexus:staging
                armor: 10.0
                resistances:
                  fire: 0.25
                critical:
                  enabled: true
                  chance: 1.0
                  multiplier: 2.0
                """);
        try (EngineFixture fixture = new EngineFixture()) {
            assertTrue(fixture.engine.start(dir).get(5, SECONDS).success());
            Map<String, DamageProfile> before = fixture.engine.profiles();
            DamageCalculation critical = fixture.engine.calculate(request("nexus:staging"));
            assertTrue(critical.valid(), critical::reason);
            assertTrue(critical.critical().triggered());
            // 100 * 2 = 200; - 10 = 190; * (1 - 0.25) = 142.5
            assertEquals(142.5, critical.finalAmount(), 1.0e-9);

            Files.writeString(profileFile, """
                    schema-version: 1
                    id: nexus:staging
                    critical:
                      enabled: true
                      chance: 0.5
                      multiplier: 99.0
                    unknown: true
                    """);
            ProfileReloadResult failed = fixture.engine.reloadProfiles().get(5, SECONDS);
            assertFalse(failed.success());
            assertEquals(2, failed.profileCount());
            assertTrue(failed.errors().stream().anyMatch(error -> error.contains("critical.multiplier")));
            assertSame(before, fixture.engine.profiles());
            assertEquals(142.5, fixture.engine.calculate(request("nexus:staging")).finalAmount(), 1.0e-9);

            Files.writeString(profileFile, """
                    schema-version: 1
                    id: nexus:staging
                    armor: 10.0
                    resistances:
                      fire: 0.25
                    critical:
                      enabled: true
                      chance: 0.0
                      multiplier: 3.0
                    """);
            ProfileReloadResult reloaded = fixture.engine.reloadProfiles().get(5, SECONDS);
            assertTrue(reloaded.success(), () -> "errors: " + reloaded.errors());
            DamageCalculation after = fixture.engine.calculate(request("nexus:staging"));
            assertTrue(after.valid(), after::reason);
            assertTrue(after.critical().enabled());
            assertFalse(after.critical().triggered());
            assertNotSame(before, fixture.engine.profiles());
            // 100 - 10 = 90; * 0.75 = 67.5; zero chance prevents critical.
            assertEquals(67.5, after.finalAmount(), 1.0e-9);
        }
    }

    @Test
    void concurrentCalculationsRemainConsistentDuringReloads() throws Exception {
        Path dir = tempDir.resolve("profiles");
        Files.createDirectories(dir);
        Path profileFile = dir.resolve("staging.yml");
        Files.writeString(profileFile, profileYaml("10.0", "0.0"));
        try (EngineFixture fixture = new EngineFixture()) {
            assertTrue(fixture.engine.start(dir).get(5, SECONDS).success());
            DamageRequest request = request("nexus:staging");
            ExecutorService reloader = Executors.newSingleThreadExecutor();
            try {
                Future<?> reloadTask = reloader.submit(() -> {
                    try {
                        for (int index = 0; index < 20; index++) {
                            Files.writeString(profileFile, profileYaml(
                                    index % 2 == 0 ? "20.0" : "10.0",
                                    index % 2 == 0 ? "0.5" : "0.0"));
                            ProfileReloadResult result = fixture.engine.reloadProfiles().get(5, SECONDS);
                            assertTrue(result.success(), () -> "errors: " + result.errors());
                        }
                    } catch (Exception error) {
                        throw new RuntimeException(error);
                    }
                });
                for (int index = 0; index < 500; index++) {
                    DamageCalculation calculation = fixture.engine.calculate(request);
                    assertTrue(calculation.valid(), calculation::reason);
                    if (Math.abs(calculation.finalAmount() - 90.0) > 1.0e-9
                            && Math.abs(calculation.finalAmount() - 40.0) > 1.0e-9) {
                        throw new AssertionError(
                                "Unexpected snapshot amount: " + calculation.finalAmount());
                    }
                    // Same snapshot gives internally consistent stages.
                    assertEquals(
                            calculation.afterMitigation(), calculation.finalAmount(), 1.0e-9);
                }
                reloadTask.get(10, SECONDS);
            } finally {
                reloader.shutdownNow();
            }
        }
    }
}
