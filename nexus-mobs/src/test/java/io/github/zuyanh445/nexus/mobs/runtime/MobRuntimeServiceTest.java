package io.github.zuyanh445.nexus.mobs.runtime;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.mobs.BossPhase;
import io.github.zuyanh445.nexus.api.mobs.BossTransitionResult;
import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import io.github.zuyanh445.nexus.api.mobs.MobDespawnResult;
import io.github.zuyanh445.nexus.api.mobs.MobRuntimeSnapshot;
import io.github.zuyanh445.nexus.api.mobs.MobSpawnRequest;
import io.github.zuyanh445.nexus.api.mobs.MobSpawnResult;
import io.github.zuyanh445.nexus.api.mobs.MobAttribute;
import io.github.zuyanh445.nexus.api.mobs.MobEquipmentSlot;
import io.github.zuyanh445.nexus.api.mobs.DropTable;
import io.github.zuyanh445.nexus.api.skills.SkillInvocation;
import io.github.zuyanh445.nexus.api.skills.SkillLocation;
import io.github.zuyanh445.nexus.api.skills.SkillsApi;
import io.github.zuyanh445.nexus.mobs.support.FakeCombatApi;
import io.github.zuyanh445.nexus.mobs.support.FakeMobPlatform;
import io.github.zuyanh445.nexus.mobs.support.FakeSkillsApi;
import io.github.zuyanh445.nexus.mobs.support.MobTestSupport;
import io.github.zuyanh445.nexus.mobs.support.TestNexusApi;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class MobRuntimeServiceTest {

    private static final SkillLocation LOCATION = new SkillLocation("world", 1.0, 64.0, 2.0, 0.0f, 0.0f);

    private static MobRuntimeService service(
            TestNexusApi api, Map<String, MobDefinition> definitions, FakeMobPlatform platform) {
        return MobTestSupport.service(api, definitions, platform, MobRuntimeLimits.defaults());
    }

    private static MobSpawnResult spawn(MobRuntimeService service, String definitionId)
            throws Exception {
        return service.spawn(new MobSpawnRequest(definitionId, "world", 1.0, 64.0, 2.0))
                .get(5, SECONDS);
    }

    private static List<SkillInvocation> invocations(
            FakeSkillsApi skills, String trigger) {
        return skills.invocations().stream()
                .filter(invocation -> invocation.trigger().equals(trigger))
                .toList();
    }

    @Test
    void spawnSuccessRegistersRecordStoresIdentityAndDispatchesSpawnTrigger() throws Exception {
        MobDefinition scout = MobTestSupport.definition(
                "example:scout",
                "minecraft:zombie",
                "Scout",
                Map.of(MobAttribute.MAX_HEALTH, 30.0),
                Map.of(MobEquipmentSlot.MAIN_HAND, "minecraft:iron_sword"),
                DropTable.EMPTY,
                null);
        TestNexusApi api = new TestNexusApi();
        FakeSkillsApi skills = new FakeSkillsApi();
        skills.addSkill("on-spawn", "MOB_SPAWN");
        api.registry().register(SkillsApi.SERVICE_KEY, skills);
        FakeMobPlatform platform = new FakeMobPlatform();
        MobRuntimeService service = service(api, Map.of("example:scout", scout), platform);
        try {
            assertTrue(skills.registeredTriggers().containsAll(Set.of(
                    "MOB_SPAWN", "MOB_DEATH", "MOB_PHASE_TRANSITION")));
            MobSpawnRequest request = new MobSpawnRequest(
                    "example:scout", "world", 10.5, 64.0, -3.25, 90.0f, -15.0f);
            MobSpawnResult result = service.spawn(request).get(5, SECONDS);

            assertTrue(result.spawned());
            assertEquals("example:scout", result.definitionId());
            assertNotNull(result.entityId());
            assertNotNull(result.instanceId());
            assertEquals("", result.reason());

            List<FakeMobPlatform.SpawnCall> calls = platform.spawnCallsSnapshot();
            assertEquals(1, calls.size());
            FakeMobPlatform.SpawnCall call = calls.get(0);
            assertEquals(scout, call.definition());
            assertEquals(request, call.request());
            assertEquals("example:scout", call.identity().definitionId());
            assertEquals(result.instanceId(), call.identity().instanceId());

            List<MobRuntimeSnapshot> snapshots = service.runtimeMobs();
            assertEquals(1, snapshots.size());
            MobRuntimeSnapshot snapshot = snapshots.get(0);
            assertEquals(result.entityId(), snapshot.entityId());
            assertEquals(result.instanceId(), snapshot.instanceId());
            assertEquals("example:scout", snapshot.definitionId());
            assertNull(snapshot.phase());
            assertEquals(Optional.of(snapshot), service.runtimeMob(result.entityId()));
            assertEquals(List.of(snapshot), service.runtimeMobs("example:scout"));
            assertTrue(service.runtimeMobs("example:missing").isEmpty());
            assertTrue(service.runtimeMob(null).isEmpty());
            assertTrue(service.isRuntimeEntity(result.entityId()));
            assertFalse(service.isBossRuntime(result.entityId()));

            List<SkillInvocation> spawnInvocations = invocations(skills, "MOB_SPAWN");
            assertEquals(1, spawnInvocations.size());
            SkillInvocation invocation = spawnInvocations.get(0);
            assertEquals("on-spawn", invocation.skillId());
            assertEquals(result.entityId(), invocation.casterId());
            assertEquals(List.of(), invocation.targetIds());
            assertEquals("example:scout", invocation.variables().get("mob_id"));
            assertEquals(result.instanceId().toString(),
                    invocation.variables().get("mob_instance_id"));
            assertEquals("world", invocation.location().world());
            assertEquals(10.5, invocation.location().x());
            assertTrue(platform.bossBarUpdatesSnapshot().isEmpty());
        } finally {
            service.close();
        }
    }

    @Test
    void spawnRejectsUnknownDefinitionAndPlatformOutcomes() throws Exception {
        MobDefinition scout = MobTestSupport.mob("example:scout");
        TestNexusApi api = new TestNexusApi();
        FakeMobPlatform platform = new FakeMobPlatform();
        MobRuntimeService service = service(api, Map.of("example:scout", scout), platform);
        try {
            MobSpawnResult unknown = spawn(service, "example:missing");
            assertEquals(MobSpawnResult.Status.REJECTED, unknown.status());
            assertTrue(unknown.reason().contains("Unknown mob definition"));
            assertTrue(platform.spawnCallsSnapshot().isEmpty());

            platform.rejectReason = "Chunk at the spawn location is not loaded";
            MobSpawnResult rejected = spawn(service, "example:scout");
            assertEquals(MobSpawnResult.Status.REJECTED, rejected.status());
            assertEquals("Chunk at the spawn location is not loaded", rejected.reason());
            assertNull(rejected.entityId());
            assertTrue(service.runtimeMobs().isEmpty());

            platform.rejectReason = null;
            platform.failReason = "Mob initialization failed: boom";
            MobSpawnResult failed = spawn(service, "example:scout");
            assertEquals(MobSpawnResult.Status.FAILED, failed.status());
            assertEquals("Mob initialization failed: boom", failed.reason());
            assertNull(failed.entityId());
            assertTrue(service.runtimeMobs().isEmpty());

            platform.failReason = null;
            platform.scheduleSpawnFailure = new IllegalStateException("scheduler stopped");
            MobSpawnResult scheduleFailed = spawn(service, "example:scout");
            assertEquals(MobSpawnResult.Status.FAILED, scheduleFailed.status());
            assertEquals("Failed to schedule mob spawn: scheduler stopped", scheduleFailed.reason());
            assertTrue(service.runtimeMobs().isEmpty());
        } finally {
            service.close();
        }
    }

    @Test
    void duplicateEntityRegistrationDiscardsNewEntityAndFailsSpawn() throws Exception {
        MobDefinition scout = MobTestSupport.mob("example:scout");
        TestNexusApi api = new TestNexusApi();
        FakeSkillsApi skills = new FakeSkillsApi();
        skills.addSkill("on-spawn", "MOB_SPAWN");
        api.registry().register(SkillsApi.SERVICE_KEY, skills);
        FakeMobPlatform platform = new FakeMobPlatform();
        UUID sharedId = UUID.fromString("00000000-0000-0000-0000-0000000000AA");
        platform.fixedEntityId = sharedId;
        MobRuntimeService service = service(api, Map.of("example:scout", scout), platform);
        try {
            MobSpawnResult first = spawn(service, "example:scout");
            assertTrue(first.spawned());
            assertEquals(sharedId, first.entityId());

            MobSpawnResult second = spawn(service, "example:scout");
            assertEquals(MobSpawnResult.Status.FAILED, second.status());
            assertTrue(second.reason().contains("already registered"));
            assertNull(second.entityId());
            assertEquals(1, service.runtimeMobs().size());
            assertEquals(1, invocations(skills, "MOB_SPAWN").size());

            List<FakeMobPlatform.CleanupCall> discards = platform.discardCallsSnapshot();
            assertEquals(1, discards.size());
            assertEquals(sharedId, discards.get(0).entityId());
            assertEquals(platform.spawnCallsSnapshot().get(1).identity(), discards.get(0).identity());
        } finally {
            service.close();
        }
    }

    @Test
    void spawnCapsRejectBeforePlatformCreation() throws Exception {
        MobDefinition alpha = MobTestSupport.mob("example:alpha");
        MobDefinition beta = MobTestSupport.mob("example:beta");
        Map<String, MobDefinition> definitions = Map.of("example:alpha", alpha, "example:beta", beta);

        FakeMobPlatform definitionPlatform = new FakeMobPlatform();
        TestNexusApi definitionApi = new TestNexusApi();
        MobRuntimeService definitionLimited = MobTestSupport.service(
                definitionApi, definitions, definitionPlatform, new MobRuntimeLimits(10, 1, 10, 10));
        try {
            assertTrue(spawn(definitionLimited, "example:alpha").spawned());
            MobSpawnResult rejected = spawn(definitionLimited, "example:alpha");
            assertEquals(MobSpawnResult.Status.REJECTED, rejected.status());
            assertTrue(rejected.reason().contains(
                    "Active mob limit for definition 'example:alpha' reached (maximum 1)"));
            assertEquals(1, definitionPlatform.spawnCallsSnapshot().size());
            assertTrue(spawn(definitionLimited, "example:beta").spawned());
        } finally {
            definitionLimited.close();
        }

        FakeMobPlatform totalPlatform = new FakeMobPlatform();
        TestNexusApi totalApi = new TestNexusApi();
        MobRuntimeService totalLimited = MobTestSupport.service(
                totalApi, definitions, totalPlatform, new MobRuntimeLimits(1, 5, 5, 10));
        try {
            assertTrue(spawn(totalLimited, "example:alpha").spawned());
            MobSpawnResult rejected = spawn(totalLimited, "example:beta");
            assertEquals(MobSpawnResult.Status.REJECTED, rejected.status());
            assertTrue(rejected.reason().contains("Active mob limit reached (maximum 1)"));
            assertEquals(1, totalPlatform.spawnCallsSnapshot().size());
        } finally {
            totalLimited.close();
        }

        FakeMobPlatform worldPlatform = new FakeMobPlatform();
        TestNexusApi worldApi = new TestNexusApi();
        MobRuntimeService worldLimited = MobTestSupport.service(
                worldApi, definitions, worldPlatform, new MobRuntimeLimits(10, 5, 1, 10));
        try {
            assertTrue(spawn(worldLimited, "example:alpha").spawned());
            MobSpawnResult rejected = worldLimited.spawn(
                    new MobSpawnRequest("example:beta", "world", 1.0, 64.0, 2.0)).get(5, SECONDS);
            assertEquals(MobSpawnResult.Status.REJECTED, rejected.status());
            assertTrue(rejected.reason().contains(
                    "Active mob limit for world 'world' reached (maximum 1)"));
            assertEquals(1, worldPlatform.spawnCallsSnapshot().size());
            MobSpawnResult otherWorld = worldLimited.spawn(
                    new MobSpawnRequest("example:beta", "nether", 1.0, 64.0, 2.0)).get(5, SECONDS);
            assertTrue(otherWorld.spawned());
            assertEquals(2, worldPlatform.spawnCallsSnapshot().size());
        } finally {
            worldLimited.close();
        }
    }

    @Test
    void pendingSpawnsReserveActiveLimitsBeforeEntityCreation() throws Exception {
        MobDefinition alpha = MobTestSupport.mob("example:alpha");
        MobDefinition beta = MobTestSupport.mob("example:beta");
        Map<String, MobDefinition> definitions = Map.of("example:alpha", alpha, "example:beta", beta);

        FakeMobPlatform totalPlatform = new FakeMobPlatform();
        totalPlatform.autoReady = false;
        TestNexusApi totalApi = new TestNexusApi();
        MobRuntimeService totalLimited = MobTestSupport.service(
                totalApi, definitions, totalPlatform, new MobRuntimeLimits(1, 5, 5, 10));
        try {
            CompletableFuture<MobSpawnResult> first = totalLimited.spawn(
                    new MobSpawnRequest("example:alpha", "world", 1.0, 64.0, 2.0));
            assertFalse(first.isDone());
            MobSpawnResult second = totalLimited.spawn(
                    new MobSpawnRequest("example:beta", "world", 1.0, 64.0, 2.0)).get(5, SECONDS);
            assertEquals(MobSpawnResult.Status.REJECTED, second.status());
            assertTrue(second.reason().contains("Active mob limit reached (maximum 1)"));
            assertEquals(1, totalPlatform.spawnCallsSnapshot().size());
            totalPlatform.spawnCallsSnapshot().get(0).callback().ready(UUID.randomUUID());
            assertTrue(first.get(5, SECONDS).spawned());
            assertEquals(1, totalLimited.runtimeMobs().size());
        } finally {
            totalLimited.close();
        }

        FakeMobPlatform definitionPlatform = new FakeMobPlatform();
        definitionPlatform.autoReady = false;
        TestNexusApi definitionApi = new TestNexusApi();
        MobRuntimeService definitionLimited = MobTestSupport.service(
                definitionApi, definitions, definitionPlatform, new MobRuntimeLimits(10, 1, 10, 10));
        try {
            definitionLimited.spawn(new MobSpawnRequest("example:alpha", "world", 1.0, 64.0, 2.0));
            MobSpawnResult sameDefinition = definitionLimited.spawn(
                    new MobSpawnRequest("example:alpha", "world", 1.0, 64.0, 2.0)).get(5, SECONDS);
            assertEquals(MobSpawnResult.Status.REJECTED, sameDefinition.status());
            assertTrue(sameDefinition.reason().contains(
                    "Active mob limit for definition 'example:alpha' reached (maximum 1)"));
            assertEquals(1, definitionPlatform.spawnCallsSnapshot().size());
            CompletableFuture<MobSpawnResult> otherDefinition = definitionLimited.spawn(
                    new MobSpawnRequest("example:beta", "world", 1.0, 64.0, 2.0));
            assertFalse(otherDefinition.isDone());
            assertEquals(2, definitionPlatform.spawnCallsSnapshot().size());
        } finally {
            definitionLimited.close();
        }

        FakeMobPlatform worldPlatform = new FakeMobPlatform();
        worldPlatform.autoReady = false;
        TestNexusApi worldApi = new TestNexusApi();
        MobRuntimeService worldLimited = MobTestSupport.service(
                worldApi, definitions, worldPlatform, new MobRuntimeLimits(10, 5, 1, 10));
        try {
            worldLimited.spawn(new MobSpawnRequest("example:alpha", "world", 1.0, 64.0, 2.0));
            MobSpawnResult sameWorld = worldLimited.spawn(
                    new MobSpawnRequest("example:beta", "world", 1.0, 64.0, 2.0)).get(5, SECONDS);
            assertEquals(MobSpawnResult.Status.REJECTED, sameWorld.status());
            assertTrue(sameWorld.reason().contains(
                    "Active mob limit for world 'world' reached (maximum 1)"));
            assertEquals(1, worldPlatform.spawnCallsSnapshot().size());
            CompletableFuture<MobSpawnResult> otherWorld = worldLimited.spawn(
                    new MobSpawnRequest("example:beta", "nether", 1.0, 64.0, 2.0));
            assertFalse(otherWorld.isDone());
            assertEquals(2, worldPlatform.spawnCallsSnapshot().size());
        } finally {
            worldLimited.close();
        }
    }

    @Test
    void spawnQueueIsBoundedAndCloseCompletesPendingSpawnAsFailed() throws Exception {
        MobDefinition scout = MobTestSupport.mob("example:scout");
        TestNexusApi api = new TestNexusApi();
        FakeMobPlatform platform = new FakeMobPlatform();
        platform.autoReady = false;
        MobRuntimeService service = MobTestSupport.service(
                api, Map.of("example:scout", scout), platform, new MobRuntimeLimits(10, 10, 10, 1));

        CompletableFuture<MobSpawnResult> pending =
                service.spawn(new MobSpawnRequest("example:scout", "world", 1.0, 64.0, 2.0));
        assertFalse(pending.isDone());
        MobSpawnResult queueFull = service.spawn(
                new MobSpawnRequest("example:scout", "world", 1.0, 64.0, 2.0)).get(5, SECONDS);
        assertEquals(MobSpawnResult.Status.REJECTED, queueFull.status());
        assertTrue(queueFull.reason().contains("Spawn queue is full (maximum 1)"));
        assertEquals(1, platform.spawnCallsSnapshot().size());

        MobIdentity pendingIdentity = platform.spawnCallsSnapshot().get(0).identity();
        service.close();
        MobSpawnResult failed = pending.get(5, SECONDS);
        assertEquals(MobSpawnResult.Status.FAILED, failed.status());
        assertTrue(failed.reason().contains("disabled"));
        assertEquals(1, platform.removeAllBossBarsCalls.get());
        assertTrue(service.runtimeMobs().isEmpty());

        ExecutionException closedSpawn = assertThrows(ExecutionException.class,
                () -> service.spawn(
                        new MobSpawnRequest("example:scout", "world", 1.0, 64.0, 2.0)).get(5, SECONDS));
        assertTrue(closedSpawn.getCause() instanceof IllegalStateException);
        ExecutionException closedDespawn = assertThrows(ExecutionException.class,
                () -> service.despawn(UUID.randomUUID()).get(5, SECONDS));
        assertTrue(closedDespawn.getCause() instanceof IllegalStateException);

        UUID lateEntity = UUID.randomUUID();
        platform.spawnCallsSnapshot().get(0).callback().ready(lateEntity);
        List<FakeMobPlatform.CleanupCall> discards = platform.discardCallsSnapshot();
        assertEquals(1, discards.size());
        assertEquals(lateEntity, discards.get(0).entityId());
        assertEquals(pendingIdentity, discards.get(0).identity());
        assertTrue(service.runtimeMobs().isEmpty());
        service.close();
    }

    @Test
    void closeCleansRecordsBossBarsAndEntitiesAndIsIdempotent() throws Exception {
        MobDefinition boss = MobTestSupport.boss("example:boss", 0.5);
        TestNexusApi api = new TestNexusApi();
        FakeMobPlatform platform = new FakeMobPlatform();
        MobRuntimeService service = service(api, Map.of("example:boss", boss), platform);
        MobSpawnResult result = spawn(service, "example:boss");
        assertTrue(result.spawned());
        assertEquals(1, service.runtimeMobs().size());
        List<FakeMobPlatform.BossBarUpdate> initialBars = platform.bossBarUpdatesSnapshot();
        assertEquals(1, initialBars.size());
        assertEquals(BossPhase.PHASE_1, initialBars.get(0).phase());
        assertEquals(1.0, initialBars.get(0).healthRatio());

        service.close();
        assertTrue(service.runtimeMobs().isEmpty());
        assertTrue(service.runtimeMob(result.entityId()).isEmpty());
        assertTrue(service.runtimeMobs("example:boss").isEmpty());
        assertEquals(1, platform.removeAllBossBarsCalls.get());
        assertTrue(platform.removedBossBar(result.entityId()));
        List<FakeMobPlatform.CleanupCall> cleanups = platform.cleanupCallsSnapshot();
        assertEquals(1, cleanups.size());
        assertEquals(result.entityId(), cleanups.get(0).entityId());
        assertEquals("example:boss", cleanups.get(0).identity().definitionId());
        assertEquals(result.instanceId(), cleanups.get(0).identity().instanceId());

        service.close();
        assertEquals(1, platform.removeAllBossBarsCalls.get());
        assertEquals(1, platform.cleanupCallsSnapshot().size());
    }

    @Test
    void closeCleansEntityForPendingDespawn() throws Exception {
        MobDefinition scout = MobTestSupport.mob("example:scout");
        TestNexusApi api = new TestNexusApi();
        FakeMobPlatform platform = new FakeMobPlatform();
        MobRuntimeService service = service(api, Map.of("example:scout", scout), platform);
        MobSpawnResult result = spawn(service, "example:scout");
        assertTrue(result.spawned());
        platform.holdDespawns = true;
        CompletableFuture<MobDespawnResult> pending = service.despawn(result.entityId());
        assertFalse(pending.isDone());
        assertEquals(1, service.runtimeMobs().size());

        service.close();
        MobDespawnResult despawnResult = pending.get(5, SECONDS);
        assertEquals(MobDespawnResult.Status.FAILED, despawnResult.status());
        assertTrue(despawnResult.reason().contains("disabled"));
        List<FakeMobPlatform.CleanupCall> cleanups = platform.cleanupCallsSnapshot();
        assertEquals(1, cleanups.size());
        assertEquals(result.entityId(), cleanups.get(0).entityId());
        assertEquals(result.instanceId(), cleanups.get(0).identity().instanceId());
        assertTrue(platform.removedBossBar(result.entityId()));
    }

    @Test
    void despawnRemovesRegisteredMobsAndRejectsUnknownOrFailedCleanup() throws Exception {
        MobDefinition scout = MobTestSupport.mob("example:scout");
        TestNexusApi api = new TestNexusApi();
        FakeMobPlatform platform = new FakeMobPlatform();
        MobRuntimeService service = service(api, Map.of("example:scout", scout), platform);
        try {
            UUID unregistered = UUID.fromString("00000000-0000-0000-0000-0000000000FF");
            MobDespawnResult notFound = service.despawn(unregistered).get(5, SECONDS);
            assertEquals(MobDespawnResult.Status.NOT_FOUND, notFound.status());
            assertEquals(unregistered, notFound.entityId());
            assertTrue(platform.despawnCalls.isEmpty());

            MobSpawnResult first = spawn(service, "example:scout");
            MobDespawnResult despawned = service.despawn(first.entityId()).get(5, SECONDS);
            assertEquals(MobDespawnResult.Status.DESPAWNED, despawned.status());
            assertEquals("", despawned.reason());
            assertTrue(service.runtimeMob(first.entityId()).isEmpty());
            assertEquals(1, platform.despawnCalls.size());
            assertEquals(first.instanceId(), platform.despawnCalls.get(0).identity().instanceId());
            MobDespawnResult again = service.despawn(first.entityId()).get(5, SECONDS);
            assertEquals(MobDespawnResult.Status.NOT_FOUND, again.status());
            assertEquals(1, platform.despawnCalls.size());

            platform.autoDespawnSuccess = false;
            platform.despawnFailureReason = "Entity identity does not match the runtime record";
            MobSpawnResult second = spawn(service, "example:scout");
            MobDespawnResult failed = service.despawn(second.entityId()).get(5, SECONDS);
            assertEquals(MobDespawnResult.Status.FAILED, failed.status());
            assertEquals("Entity identity does not match the runtime record", failed.reason());
            assertEquals(Optional.of(service.runtimeMobs().get(0)), service.runtimeMob(second.entityId()));
            assertEquals(second.entityId(), service.runtimeMobs().get(0).entityId());
            assertFalse(platform.removedBossBar(second.entityId()));

            platform.autoDespawnSuccess = true;
            MobDespawnResult retried = service.despawn(second.entityId()).get(5, SECONDS);
            assertEquals(MobDespawnResult.Status.DESPAWNED, retried.status());
            assertTrue(service.runtimeMob(second.entityId()).isEmpty());
            assertTrue(platform.removedBossBar(second.entityId()));

            platform.scheduleDespawnFailure = new IllegalStateException("scheduler stopped");
            MobSpawnResult third = spawn(service, "example:scout");
            MobDespawnResult scheduleFailed = service.despawn(third.entityId()).get(5, SECONDS);
            assertEquals(MobDespawnResult.Status.FAILED, scheduleFailed.status());
            assertEquals("Failed to schedule despawn: scheduler stopped", scheduleFailed.reason());
            assertFalse(platform.removedBossBar(third.entityId()));
            assertEquals(1, service.runtimeMobs().size());
            assertEquals(third.entityId(), service.runtimeMobs().get(0).entityId());
            platform.scheduleDespawnFailure = null;
            assertEquals(MobDespawnResult.Status.DESPAWNED,
                    service.despawn(third.entityId()).get(5, SECONDS).status());
            assertTrue(service.runtimeMob(third.entityId()).isEmpty());
        } finally {
            service.close();
        }
    }

    @Test
    void failedDespawnKeepsRecordAndDuplicateDespawnIsRejectedWhilePending() throws Exception {
        MobDefinition boss = MobTestSupport.boss("example:boss", 0.5);
        TestNexusApi api = new TestNexusApi();
        FakeMobPlatform platform = new FakeMobPlatform();
        MobRuntimeService service = service(api, Map.of("example:boss", boss), platform);
        try {
            MobSpawnResult result = spawn(service, "example:boss");
            assertTrue(result.spawned());
            platform.holdDespawns = true;
            CompletableFuture<MobDespawnResult> pending = service.despawn(result.entityId());
            assertFalse(pending.isDone());
            assertTrue(service.runtimeMob(result.entityId()).isPresent());
            assertEquals(BossPhase.PHASE_1,
                    service.runtimeMob(result.entityId()).orElseThrow().phase());
            assertEquals(1, platform.despawnCalls.size());

            MobDespawnResult duplicate = service.despawn(result.entityId()).get(5, SECONDS);
            assertEquals(MobDespawnResult.Status.FAILED, duplicate.status());
            assertTrue(duplicate.reason().contains("already in progress"));
            assertEquals(1, platform.despawnCalls.size());
            assertTrue(service.runtimeMob(result.entityId()).isPresent());
            assertFalse(platform.removedBossBar(result.entityId()));

            platform.despawnCalls.get(0).completion().completed(false, "entity still present");
            MobDespawnResult failed = pending.get(5, SECONDS);
            assertEquals(MobDespawnResult.Status.FAILED, failed.status());
            assertEquals("entity still present", failed.reason());
            assertTrue(service.runtimeMob(result.entityId()).isPresent());
            assertFalse(platform.removedBossBar(result.entityId()));

            platform.holdDespawns = false;
            MobDespawnResult retried = service.despawn(result.entityId()).get(5, SECONDS);
            assertEquals(MobDespawnResult.Status.DESPAWNED, retried.status());
            assertTrue(service.runtimeMob(result.entityId()).isEmpty());
            assertTrue(platform.removedBossBar(result.entityId()));
            assertEquals(2, platform.despawnCalls.size());
        } finally {
            service.close();
        }
    }

    @Test
    void claimDeathRemovesRecordDispatchesDeathTriggerOnceAndCleansBossBar() throws Exception {
        MobDefinition boss = MobTestSupport.boss("example:boss", 0.5);
        TestNexusApi api = new TestNexusApi();
        FakeSkillsApi skills = new FakeSkillsApi();
        skills.addSkill("on-death", "MOB_DEATH");
        api.registry().register(SkillsApi.SERVICE_KEY, skills);
        FakeMobPlatform platform = new FakeMobPlatform();
        MobRuntimeService service = service(api, Map.of("example:boss", boss), platform);
        try {
            MobSpawnResult result = spawn(service, "example:boss");
            assertTrue(result.spawned());
            Optional<MobRuntimeRecord> claimed = service.claimDeath(result.entityId(), LOCATION);
            assertTrue(claimed.isPresent());
            assertEquals(result.instanceId(), claimed.get().identity().instanceId());
            assertTrue(service.runtimeMobs().isEmpty());
            assertTrue(platform.removedBossBar(result.entityId()));
            List<SkillInvocation> deathInvocations = invocations(skills, "MOB_DEATH");
            assertEquals(1, deathInvocations.size());
            SkillInvocation invocation = deathInvocations.get(0);
            assertEquals("on-death", invocation.skillId());
            assertEquals(result.entityId(), invocation.casterId());
            assertEquals(LOCATION, invocation.location());
            assertEquals("example:boss", invocation.variables().get("mob_id"));
            assertEquals(result.instanceId().toString(),
                    invocation.variables().get("mob_instance_id"));

            assertTrue(service.claimDeath(result.entityId(), LOCATION).isEmpty());
            assertEquals(1, invocations(skills, "MOB_DEATH").size());
            assertTrue(service.claimDeath(UUID.randomUUID(), LOCATION).isEmpty());
        } finally {
            service.close();
        }
    }

    @Test
    void externalRemovalCleansRecordWithoutDeathTrigger() throws Exception {
        MobDefinition boss = MobTestSupport.boss("example:boss", 0.5);
        TestNexusApi api = new TestNexusApi();
        FakeSkillsApi skills = new FakeSkillsApi();
        skills.addSkill("on-death", "MOB_DEATH");
        skills.addSkill("on-phase", "MOB_PHASE_TRANSITION");
        api.registry().register(SkillsApi.SERVICE_KEY, skills);
        FakeMobPlatform platform = new FakeMobPlatform();
        MobRuntimeService service = service(api, Map.of("example:boss", boss), platform);
        try {
            MobSpawnResult result = spawn(service, "example:boss");
            assertTrue(result.spawned());
            assertTrue(service.handleExternalRemoval(result.entityId()));
            assertTrue(service.runtimeMobs().isEmpty());
            assertTrue(platform.removedBossBar(result.entityId()));
            assertTrue(invocations(skills, "MOB_DEATH").isEmpty());
            assertTrue(invocations(skills, "MOB_PHASE_TRANSITION").isEmpty());
            assertFalse(service.handleExternalRemoval(result.entityId()));
            assertFalse(service.handleExternalRemoval(null));
            assertTrue(service.handleBossHealthChange(
                    result.entityId(), 0.1, 10, LOCATION).isEmpty());
        } finally {
            service.close();
        }
    }

    @Test
    void bossHealthChangeUpdatesBarAndTransitionsPhaseOnce() throws Exception {
        MobDefinition boss = MobTestSupport.boss("example:boss", 0.5);
        TestNexusApi api = new TestNexusApi();
        FakeSkillsApi skills = new FakeSkillsApi();
        skills.addSkill("on-phase", "MOB_PHASE_TRANSITION");
        api.registry().register(SkillsApi.SERVICE_KEY, skills);
        FakeMobPlatform platform = new FakeMobPlatform();
        MobRuntimeService service = service(api, Map.of("example:boss", boss), platform);
        try {
            MobSpawnResult result = spawn(service, "example:boss");
            assertTrue(result.spawned());
            assertEquals(BossPhase.PHASE_1, service.runtimeMob(result.entityId()).orElseThrow().phase());
            assertEquals(1, platform.bossBarUpdatesSnapshot().size());

            Optional<BossTransitionResult> above =
                    service.handleBossHealthChange(result.entityId(), 0.8, 10, LOCATION);
            assertTrue(above.isPresent());
            assertFalse(above.get().transitioned());
            assertEquals(BossPhase.PHASE_1, above.get().currentPhase());
            FakeMobPlatform.BossBarUpdate last = platform.bossBarUpdatesSnapshot().get(1);
            assertEquals(0.8, last.healthRatio());
            assertEquals(BossPhase.PHASE_1, last.phase());
            assertEquals(BossPhase.PHASE_1, service.runtimeMob(result.entityId()).orElseThrow().phase());
            assertTrue(invocations(skills, "MOB_PHASE_TRANSITION").isEmpty());

            Optional<BossTransitionResult> transition =
                    service.handleBossHealthChange(result.entityId(), 0.5, 20, LOCATION);
            assertTrue(transition.isPresent());
            assertTrue(transition.get().transitioned());
            assertEquals(BossPhase.PHASE_1, transition.get().previousPhase());
            assertEquals(BossPhase.PHASE_2, transition.get().currentPhase());
            assertEquals(BossPhase.PHASE_2, service.runtimeMob(result.entityId()).orElseThrow().phase());
            last = platform.bossBarUpdatesSnapshot().get(2);
            assertEquals(0.5, last.healthRatio());
            assertEquals(BossPhase.PHASE_2, last.phase());
            List<SkillInvocation> phaseInvocations = invocations(skills, "MOB_PHASE_TRANSITION");
            assertEquals(1, phaseInvocations.size());
            assertEquals("on-phase", phaseInvocations.get(0).skillId());
            assertEquals("PHASE_2", phaseInvocations.get(0).variables().get("phase"));
            assertEquals("PHASE_1", phaseInvocations.get(0).variables().get("previous_phase"));
            assertEquals("example:boss", phaseInvocations.get(0).variables().get("mob_id"));
            assertEquals(LOCATION, phaseInvocations.get(0).location());

            Optional<BossTransitionResult> again =
                    service.handleBossHealthChange(result.entityId(), 0.2, 30, LOCATION);
            assertTrue(again.isPresent());
            assertFalse(again.get().transitioned());
            assertEquals(BossPhase.PHASE_2, again.get().currentPhase());
            assertEquals(1, invocations(skills, "MOB_PHASE_TRANSITION").size());
            assertEquals(BossPhase.PHASE_2, platform.bossBarUpdatesSnapshot().get(3).phase());

            MobDefinition scout = MobTestSupport.mob("example:scout");
            MobRuntimeService mixed = service(
                    api, Map.of("example:boss", boss, "example:scout", scout), platform);
            try {
                MobSpawnResult nonBoss = spawn(mixed, "example:scout");
                int barUpdates = platform.bossBarUpdatesSnapshot().size();
                assertTrue(mixed.handleBossHealthChange(
                        nonBoss.entityId(), 0.2, 40, LOCATION).isEmpty());
                assertEquals(barUpdates, platform.bossBarUpdatesSnapshot().size());
                assertTrue(mixed.handleBossHealthChange(
                        UUID.randomUUID(), 0.2, 40, LOCATION).isEmpty());
            } finally {
                mixed.close();
            }

            assertThrows(IllegalArgumentException.class,
                    () -> service.handleBossHealthChange(result.entityId(), 1.5, 50, LOCATION));
        } finally {
            service.close();
        }
    }

    @Test
    void concurrentBossHealthChangesTransitionAndDispatchOnlyOnce() throws Exception {
        MobDefinition boss = MobTestSupport.boss("example:boss", 0.5);
        TestNexusApi api = new TestNexusApi();
        FakeSkillsApi skills = new FakeSkillsApi();
        skills.addSkill("on-phase", "MOB_PHASE_TRANSITION");
        api.registry().register(SkillsApi.SERVICE_KEY, skills);
        FakeMobPlatform platform = new FakeMobPlatform();
        MobRuntimeService service = service(api, Map.of("example:boss", boss), platform);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            MobSpawnResult result = spawn(service, "example:boss");
            assertTrue(result.spawned());
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Optional<BossTransitionResult>>> futures = new ArrayList<>();
            for (int index = 0; index < 2; index++) {
                futures.add(executor.submit(() -> {
                    start.await(5, SECONDS);
                    return service.handleBossHealthChange(result.entityId(), 0.4, 60, LOCATION);
                }));
            }
            start.countDown();
            int transitions = 0;
            for (Future<Optional<BossTransitionResult>> future : futures) {
                Optional<BossTransitionResult> outcome = future.get(5, SECONDS);
                assertTrue(outcome.isPresent());
                if (outcome.get().transitioned()) {
                    transitions++;
                }
            }
            assertEquals(1, transitions);
            assertEquals(BossPhase.PHASE_2, service.runtimeMob(result.entityId()).orElseThrow().phase());
            assertEquals(1, invocations(skills, "MOB_PHASE_TRANSITION").size());
        } finally {
            executor.shutdownNow();
            service.close();
        }
    }

    @Test
    void mobAttackRoutingRequiresRegisteredMobAndOptionalCombat() throws Exception {
        MobDefinition scout = MobTestSupport.mob("example:scout");
        TestNexusApi api = new TestNexusApi();
        FakeMobPlatform platform = new FakeMobPlatform();
        MobRuntimeService service = service(api, Map.of("example:scout", scout), platform);
        try {
            MobSpawnResult result = spawn(service, "example:scout");
            UUID target = UUID.randomUUID();
            assertFalse(service.routeMobAttack(result.entityId(), target, 4.0));
            assertFalse(service.routeMobAttack(UUID.randomUUID(), target, 4.0));
            assertFalse(service.routeMobAttack(result.entityId(), result.entityId(), 4.0));
            assertFalse(service.routeMobAttack(null, target, 4.0));
            assertFalse(service.routeMobAttack(result.entityId(), null, 4.0));

            FakeCombatApi combat = new FakeCombatApi();
            api.registry().register(
                    io.github.zuyanh445.nexus.api.combat.CombatApi.SERVICE_KEY, combat);
            assertTrue(service.routeMobAttack(result.entityId(), target, 4.0));
            assertEquals(1, combat.appliedRequests().size());
            assertEquals(result.entityId(), combat.appliedRequests().get(0).sourceEntityId());
            assertEquals(target, combat.appliedRequests().get(0).targetId());

            assertTrue(service.handleExternalRemoval(result.entityId()));
            assertFalse(service.routeMobAttack(result.entityId(), target, 4.0));
            assertEquals(1, combat.appliedRequests().size());
        } finally {
            service.close();
        }
    }

    @Test
    void runtimeLimitsAreBoundedAndServiceRejectsUnknownDefinitions() {
        TestNexusApi api = new TestNexusApi();
        FakeMobPlatform platform = new FakeMobPlatform();
        Map<String, MobDefinition> definitions = new HashMap<>();
        MobRuntimeService service = service(api, definitions, platform);
        try {
            assertTrue(service.runtimeMobs().isEmpty());
            assertTrue(service.runtimeMobs((String) null).isEmpty());
        } finally {
            service.close();
        }
    }
}
