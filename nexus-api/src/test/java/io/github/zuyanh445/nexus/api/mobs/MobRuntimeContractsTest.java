package io.github.zuyanh445.nexus.api.mobs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.Test;

class MobRuntimeContractsTest {

    private static final UUID ENTITY_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID INSTANCE_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    void spawnRequestValidatesAndCopiesValues() {
        MobSpawnRequest request = new MobSpawnRequest(
                "example:scout", "world", 1.5, 64.0, -2.5, 90.0f, -15.0f);
        assertEquals("example:scout", request.definitionId());
        assertEquals("world", request.world());
        assertEquals(1.5, request.x());
        assertEquals(64.0, request.y());
        assertEquals(-2.5, request.z());
        assertEquals(90.0f, request.yaw());
        assertEquals(-15.0f, request.pitch());

        MobSpawnRequest simple = new MobSpawnRequest("example:scout", "world", 1.0, 2.0, 3.0);
        assertEquals(0.0f, simple.yaw());
        assertEquals(0.0f, simple.pitch());

        assertThrows(NullPointerException.class,
                () -> new MobSpawnRequest(null, "world", 1, 2, 3));
        assertThrows(NullPointerException.class,
                () -> new MobSpawnRequest("example:scout", null, 1, 2, 3));
        assertThrows(IllegalArgumentException.class,
                () -> new MobSpawnRequest("BAD", "world", 1, 2, 3));
        assertThrows(IllegalArgumentException.class,
                () -> new MobSpawnRequest("example:scout", "  ", 1, 2, 3));
        assertThrows(IllegalArgumentException.class,
                () -> new MobSpawnRequest(
                        "example:scout", "x".repeat(MobSpawnRequest.MAX_WORLD_NAME_LENGTH + 1),
                        1, 2, 3));
        assertThrows(IllegalArgumentException.class,
                () -> new MobSpawnRequest("example:scout", "world", Double.NaN, 2, 3));
        assertThrows(IllegalArgumentException.class,
                () -> new MobSpawnRequest("example:scout", "world", 1, Double.POSITIVE_INFINITY, 3));
        assertThrows(IllegalArgumentException.class,
                () -> new MobSpawnRequest("example:scout", "world", 1, 2, 3, Float.NaN, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new MobSpawnRequest("example:scout", "world", 1, 2, 3, 0, Float.NEGATIVE_INFINITY));
    }

    @Test
    void spawnResultEnforcesStatusInvariants() {
        MobSpawnResult spawned = MobSpawnResult.spawned("example:scout", ENTITY_ID, INSTANCE_ID);
        assertTrue(spawned.spawned());
        assertEquals(MobSpawnResult.Status.SPAWNED, spawned.status());
        assertEquals(ENTITY_ID, spawned.entityId());
        assertEquals(INSTANCE_ID, spawned.instanceId());
        assertEquals("", spawned.reason());

        MobSpawnResult rejected = MobSpawnResult.rejected("example:scout", "Unknown mob definition");
        assertFalse(rejected.spawned());
        assertEquals(MobSpawnResult.Status.REJECTED, rejected.status());
        assertEquals(null, rejected.entityId());
        assertEquals(null, rejected.instanceId());
        assertEquals("Unknown mob definition", rejected.reason());

        MobSpawnResult failed = MobSpawnResult.failed("example:scout", "Initialization failed");
        assertEquals(MobSpawnResult.Status.FAILED, failed.status());
        assertEquals(null, failed.entityId());
        assertEquals("Initialization failed", failed.reason());

        assertThrows(NullPointerException.class,
                () -> new MobSpawnResult(MobSpawnResult.Status.SPAWNED, "example:scout", null, INSTANCE_ID, ""));
        assertThrows(IllegalArgumentException.class,
                () -> new MobSpawnResult(
                        MobSpawnResult.Status.SPAWNED, "example:scout", ENTITY_ID, INSTANCE_ID, "reason"));
        assertThrows(IllegalArgumentException.class,
                () -> new MobSpawnResult(
                        MobSpawnResult.Status.FAILED, "example:scout", ENTITY_ID, null, "reason"));
        assertThrows(IllegalArgumentException.class,
                () -> new MobSpawnResult(MobSpawnResult.Status.REJECTED, "example:scout", null, null, " "));
        assertThrows(IllegalArgumentException.class,
                () -> new MobSpawnResult(MobSpawnResult.Status.REJECTED, "BAD", null, null, "reason"));
    }

    @Test
    void despawnResultEnforcesStatusInvariants() {
        MobDespawnResult despawned = new MobDespawnResult(
                MobDespawnResult.Status.DESPAWNED, ENTITY_ID, "");
        assertTrue(despawned.despawned());
        assertEquals(ENTITY_ID, despawned.entityId());
        MobDespawnResult notFound = new MobDespawnResult(
                MobDespawnResult.Status.NOT_FOUND, ENTITY_ID, "missing");
        assertFalse(notFound.despawned());
        MobDespawnResult failed = new MobDespawnResult(
                MobDespawnResult.Status.FAILED, ENTITY_ID, "failed");
        assertFalse(failed.despawned());

        assertThrows(NullPointerException.class,
                () -> new MobDespawnResult(MobDespawnResult.Status.DESPAWNED, null, ""));
        assertThrows(IllegalArgumentException.class,
                () -> new MobDespawnResult(MobDespawnResult.Status.FAILED, ENTITY_ID, " "));
    }

    @Test
    void runtimeSnapshotValidatesFields() {
        MobRuntimeSnapshot phaseOne = new MobRuntimeSnapshot(
                ENTITY_ID, INSTANCE_ID, "example:boss", BossPhase.PHASE_1);
        assertEquals(ENTITY_ID, phaseOne.entityId());
        assertEquals(INSTANCE_ID, phaseOne.instanceId());
        assertEquals("example:boss", phaseOne.definitionId());
        assertEquals(BossPhase.PHASE_1, phaseOne.phase());

        MobRuntimeSnapshot nonBoss = new MobRuntimeSnapshot(
                ENTITY_ID, INSTANCE_ID, "example:scout", null);
        assertEquals(null, nonBoss.phase());

        assertThrows(NullPointerException.class,
                () -> new MobRuntimeSnapshot(null, INSTANCE_ID, "example:scout", null));
        assertThrows(NullPointerException.class,
                () -> new MobRuntimeSnapshot(ENTITY_ID, null, "example:scout", null));
        assertThrows(IllegalArgumentException.class,
                () -> new MobRuntimeSnapshot(ENTITY_ID, INSTANCE_ID, "BAD", null));
    }

    @Test
    void mobsApiDefaultRuntimeMethodsAreCompatibleAndFailClosed() throws Exception {
        MobsApi legacy = new MobsApi() {
            @Override
            public List<MobDefinition> definitions() {
                return List.of();
            }

            @Override
            public Optional<MobDefinition> definition(String id) {
                return Optional.empty();
            }

            @Override
            public CompletableFuture<MobReloadResult> reload() {
                return CompletableFuture.completedFuture(new MobReloadResult(true, 0, List.of()));
            }
        };
        MobSpawnRequest request = new MobSpawnRequest("example:scout", "world", 1, 2, 3);
        ExecutionException spawnError = assertThrows(ExecutionException.class,
                () -> legacy.spawn(request).get());
        assertTrue(spawnError.getCause() instanceof UnsupportedOperationException);
        ExecutionException despawnError = assertThrows(ExecutionException.class,
                () -> legacy.despawn(ENTITY_ID).get());
        assertTrue(despawnError.getCause() instanceof UnsupportedOperationException);
        assertTrue(legacy.runtimeMobs().isEmpty());
        assertTrue(legacy.runtimeMobs("example:scout").isEmpty());
        assertTrue(legacy.runtimeMob(ENTITY_ID).isEmpty());
        assertThrows(NullPointerException.class, () -> legacy.spawn(null));
        assertThrows(NullPointerException.class, () -> legacy.despawn(null));
    }
}
