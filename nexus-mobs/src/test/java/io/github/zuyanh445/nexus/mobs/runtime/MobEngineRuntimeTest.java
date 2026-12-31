package io.github.zuyanh445.nexus.mobs.runtime;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import io.github.zuyanh445.nexus.api.mobs.MobReloadResult;
import io.github.zuyanh445.nexus.api.mobs.MobRuntimeSnapshot;
import io.github.zuyanh445.nexus.api.mobs.MobSpawnRequest;
import io.github.zuyanh445.nexus.api.mobs.MobSpawnResult;
import io.github.zuyanh445.nexus.mobs.engine.MobEngine;
import io.github.zuyanh445.nexus.mobs.engine.MobLimits;
import io.github.zuyanh445.nexus.mobs.support.FakeMobPlatform;
import io.github.zuyanh445.nexus.mobs.support.MobTestSupport;
import io.github.zuyanh445.nexus.mobs.support.TestNexusApi;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MobEngineRuntimeTest {

    @TempDir
    Path tempDir;

    private static String mobYaml(String displayName, String maxHealth) {
        return """
                schema-version: 1
                id: example:alpha
                entity-type: minecraft:zombie
                display-name: %s
                attributes:
                  minecraft:max_health: %s
                """.formatted(displayName, maxHealth);
    }

    private static MobSpawnResult spawn(MobEngine engine, String definitionId) throws Exception {
        return engine.spawn(new MobSpawnRequest(definitionId, "world", 1.0, 64.0, 2.0))
                .get(5, SECONDS);
    }

    @Test
    void engineWithoutRuntimeKeepsM22OneDefaults() throws Exception {
        MobEngine engine = new MobEngine(MobLimits.defaults());
        try {
            ExecutionException spawnError = assertThrows(ExecutionException.class,
                    () -> engine.spawn(new MobSpawnRequest("example:alpha", "world", 1, 2, 3))
                            .get(5, SECONDS));
            assertTrue(spawnError.getCause() instanceof UnsupportedOperationException);
            ExecutionException despawnError = assertThrows(ExecutionException.class,
                    () -> engine.despawn(UUID.randomUUID()).get(5, SECONDS));
            assertTrue(despawnError.getCause() instanceof UnsupportedOperationException);
            assertTrue(engine.runtimeMobs().isEmpty());
            assertTrue(engine.runtimeMobs("example:alpha").isEmpty());
            assertTrue(engine.runtimeMob(UUID.randomUUID()).isEmpty());
            assertThrows(NullPointerException.class, () -> engine.spawn(null));
            assertThrows(NullPointerException.class, () -> engine.despawn(null));
        } finally {
            engine.close();
        }
    }

    @Test
    void attachedRuntimeSpawnsDelegatesReloadsAndCleansOnEngineClose() throws Exception {
        Path mobs = tempDir.resolve("mobs");
        Files.createDirectories(mobs);
        Files.writeString(mobs.resolve("alpha.yml"), mobYaml("Alpha", "30.0"));
        TestNexusApi api = new TestNexusApi();
        FakeMobPlatform platform = new FakeMobPlatform();
        MobEngine engine = new MobEngine(MobLimits.defaults());
        MobRuntimeService runtime =
                MobTestSupport.service(api, java.util.Map.of(), platform, MobRuntimeLimits.defaults());
        // Replace the empty definition lookup with the real engine lookup.
        runtime.close();
        MobRuntimeService attached = new MobRuntimeService(
                api,
                engine::definition,
                platform,
                MobRuntimeLimits.defaults(),
                MobTestSupport.silentLogger());
        engine.attachRuntime(attached);
        assertTrue(engine.start(mobs).get(5, SECONDS).success());
        try {
            MobSpawnResult first = spawn(engine, "example:alpha");
            assertTrue(first.spawned());
            assertEquals(1, engine.runtimeMobs().size());
            MobRuntimeSnapshot snapshot = engine.runtimeMob(first.entityId()).orElseThrow();
            assertEquals(first.instanceId(), snapshot.instanceId());
            assertEquals(List.of(snapshot), engine.runtimeMobs("example:alpha"));

            Files.writeString(mobs.resolve("alpha.yml"), mobYaml("Alpha Two", "50.0"));
            MobReloadResult reload = engine.reload().get(5, SECONDS);
            assertTrue(reload.success(), () -> "errors: " + reload.errors());
            assertEquals("Alpha Two", engine.definition("example:alpha")
                    .map(MobDefinition::displayName).orElseThrow());
            assertEquals(1, engine.runtimeMobs().size());
            assertEquals(30.0, platform.spawnCallsSnapshot().get(0)
                    .definition().attributes().values().iterator().next());

            MobSpawnResult second = spawn(engine, "example:alpha");
            assertTrue(second.spawned());
            List<FakeMobPlatform.SpawnCall> calls = platform.spawnCallsSnapshot();
            assertEquals(2, calls.size());
            assertEquals("Alpha Two", calls.get(1).definition().displayName());
            assertEquals(50.0, calls.get(1).definition().attributes().values().iterator().next());
            assertEquals(2, engine.runtimeMobs().size());

            MobRuntimeService duplicateRuntime = new MobRuntimeService(
                    api,
                    id -> Optional.empty(),
                    new FakeMobPlatform(),
                    MobRuntimeLimits.defaults(),
                    MobTestSupport.silentLogger());
            assertThrows(IllegalStateException.class,
                    () -> engine.attachRuntime(duplicateRuntime));
            duplicateRuntime.close();

            engine.close();
            assertTrue(engine.runtimeMobs().isEmpty());
            assertTrue(engine.runtimeMob(first.entityId()).isEmpty());
            List<FakeMobPlatform.CleanupCall> cleanups = platform.cleanupCallsSnapshot();
            assertEquals(2, cleanups.size());
            assertTrue(cleanups.stream().anyMatch(
                    call -> call.entityId().equals(first.entityId())));
            assertTrue(cleanups.stream().anyMatch(
                    call -> call.entityId().equals(second.entityId())));
            assertNotNull(first.entityId());
            assertThrows(IllegalStateException.class, () -> engine.attachRuntime(duplicateRuntime));
        } finally {
            engine.close();
        }
    }
}
