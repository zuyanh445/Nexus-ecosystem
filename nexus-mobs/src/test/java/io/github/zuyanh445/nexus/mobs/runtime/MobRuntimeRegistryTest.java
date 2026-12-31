package io.github.zuyanh445.nexus.mobs.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import io.github.zuyanh445.nexus.api.mobs.MobRuntimeSnapshot;
import io.github.zuyanh445.nexus.mobs.support.MobTestSupport;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MobRuntimeRegistryTest {

    private static MobRuntimeRecord record(
            String entityId, MobDefinition definition, String worldName, UUID instanceId) {
        return new MobRuntimeRecord(
                UUID.fromString(entityId),
                new MobIdentity(definition.id(), instanceId),
                definition,
                worldName);
    }

    @Test
    void registersLooksUpCountsAndRemovesRecords() {
        MobRuntimeLimits limits = new MobRuntimeLimits(10, 5, 5, 5);
        MobRuntimeRegistry registry = new MobRuntimeRegistry(limits);
        MobDefinition alpha = MobTestSupport.mob("example:alpha");
        MobDefinition beta = MobTestSupport.boss("example:beta", 0.5);
        MobRuntimeRecord first = record(
                "00000000-0000-0000-0000-000000000002", alpha, "world",
                UUID.fromString("10000000-0000-0000-0000-000000000001"));
        MobRuntimeRecord second = record(
                "00000000-0000-0000-0000-000000000001", beta, "world",
                UUID.fromString("10000000-0000-0000-0000-000000000002"));

        assertEquals(MobRuntimeRegistry.Registration.REGISTERED, registry.register(first));
        assertEquals(MobRuntimeRegistry.Registration.REGISTERED, registry.register(second));
        assertEquals(2, registry.size());
        assertEquals(1, registry.countByDefinition("example:alpha"));
        assertEquals(1, registry.countByDefinition("example:beta"));
        assertEquals(0, registry.countByDefinition("example:missing"));
        assertEquals(0, registry.countByDefinition(null));
        assertEquals(2, registry.countByWorld("world"));
        assertEquals(0, registry.countByWorld(null));
        assertTrue(registry.contains(first.entityId()));
        assertFalse(registry.contains(null));
        assertEquals(first, registry.find(first.entityId()).orElseThrow());
        assertTrue(registry.find(UUID.randomUUID()).isEmpty());

        List<MobRuntimeSnapshot> snapshots = registry.snapshots();
        assertEquals(List.of(second.entityId(), first.entityId()),
                snapshots.stream().map(MobRuntimeSnapshot::entityId).toList());
        assertEquals(io.github.zuyanh445.nexus.api.mobs.BossPhase.PHASE_1, snapshots.get(0).phase());
        assertEquals(null, snapshots.get(1).phase());
        assertThrows(UnsupportedOperationException.class, snapshots::clear);
        assertEquals(List.of(first.snapshot()), registry.snapshots("example:alpha"));
        assertTrue(registry.snapshots("example:missing").isEmpty());
        assertTrue(registry.snapshots(null).isEmpty());
        assertEquals(first.snapshot(), registry.snapshot(first.entityId()).orElseThrow());
        assertTrue(registry.snapshot(null).isEmpty());

        assertEquals(first, registry.remove(first.entityId()).orElseThrow());
        assertTrue(registry.remove(first.entityId()).isEmpty());
        assertTrue(registry.remove(null).isEmpty());
        assertEquals(1, registry.size());
        assertEquals(List.of(second.snapshot()), registry.snapshots());
    }

    @Test
    void rejectsDuplicateEntityAndInstanceIdentities() {
        MobRuntimeRegistry registry = new MobRuntimeRegistry(MobRuntimeLimits.defaults());
        MobDefinition alpha = MobTestSupport.mob("example:alpha");
        UUID entityId = UUID.randomUUID();
        UUID instanceId = UUID.randomUUID();
        MobRuntimeRecord first = new MobRuntimeRecord(
                entityId, new MobIdentity("example:alpha", instanceId), alpha, "world");
        assertEquals(MobRuntimeRegistry.Registration.REGISTERED, registry.register(first));

        MobRuntimeRecord duplicateEntity = new MobRuntimeRecord(
                entityId, new MobIdentity("example:alpha", UUID.randomUUID()), alpha, "world");
        assertEquals(MobRuntimeRegistry.Registration.DUPLICATE_ENTITY,
                registry.register(duplicateEntity));

        MobRuntimeRecord duplicateInstance = new MobRuntimeRecord(
                UUID.randomUUID(), new MobIdentity("example:alpha", instanceId), alpha, "world");
        assertEquals(MobRuntimeRegistry.Registration.DUPLICATE_INSTANCE,
                registry.register(duplicateInstance));
        assertEquals(1, registry.size());
    }

    @Test
    void enforcesTotalDefinitionAndWorldLimitsAtomically() {
        MobDefinition alpha = MobTestSupport.mob("example:alpha");
        MobDefinition beta = MobTestSupport.mob("example:beta");

        MobRuntimeRegistry totalLimited = new MobRuntimeRegistry(new MobRuntimeLimits(1, 5, 5, 5));
        assertEquals(MobRuntimeRegistry.Registration.REGISTERED, totalLimited.register(
                new MobRuntimeRecord(
                        UUID.randomUUID(), new MobIdentity("example:alpha", UUID.randomUUID()),
                        alpha, "world")));
        assertEquals(MobRuntimeRegistry.Registration.LIMIT_TOTAL, totalLimited.register(
                new MobRuntimeRecord(
                        UUID.randomUUID(), new MobIdentity("example:beta", UUID.randomUUID()),
                        beta, "world")));

        MobRuntimeRegistry definitionLimited =
                new MobRuntimeRegistry(new MobRuntimeLimits(10, 1, 10, 5));
        assertEquals(MobRuntimeRegistry.Registration.REGISTERED, definitionLimited.register(
                new MobRuntimeRecord(
                        UUID.randomUUID(), new MobIdentity("example:alpha", UUID.randomUUID()),
                        alpha, "world")));
        assertEquals(MobRuntimeRegistry.Registration.LIMIT_DEFINITION, definitionLimited.register(
                new MobRuntimeRecord(
                        UUID.randomUUID(), new MobIdentity("example:alpha", UUID.randomUUID()),
                        alpha, "other")));
        assertEquals(MobRuntimeRegistry.Registration.REGISTERED, definitionLimited.register(
                new MobRuntimeRecord(
                        UUID.randomUUID(), new MobIdentity("example:beta", UUID.randomUUID()),
                        beta, "other")));

        MobRuntimeRegistry worldLimited = new MobRuntimeRegistry(new MobRuntimeLimits(10, 10, 1, 5));
        assertEquals(MobRuntimeRegistry.Registration.REGISTERED, worldLimited.register(
                new MobRuntimeRecord(
                        UUID.randomUUID(), new MobIdentity("example:alpha", UUID.randomUUID()),
                        alpha, "world")));
        assertEquals(MobRuntimeRegistry.Registration.LIMIT_WORLD, worldLimited.register(
                new MobRuntimeRecord(
                        UUID.randomUUID(), new MobIdentity("example:beta", UUID.randomUUID()),
                        beta, "world")));
        assertEquals(MobRuntimeRegistry.Registration.REGISTERED, worldLimited.register(
                new MobRuntimeRecord(
                        UUID.randomUUID(), new MobIdentity("example:beta", UUID.randomUUID()),
                        beta, "other")));
    }

    @Test
    void drainAndCloseRejectLaterRegistrations() {
        MobRuntimeRegistry registry = new MobRuntimeRegistry(MobRuntimeLimits.defaults());
        MobDefinition alpha = MobTestSupport.mob("example:alpha");
        MobRuntimeRecord record = new MobRuntimeRecord(
                UUID.randomUUID(), new MobIdentity("example:alpha", UUID.randomUUID()),
                alpha, "world");
        assertEquals(MobRuntimeRegistry.Registration.REGISTERED, registry.register(record));
        List<MobRuntimeRecord> drained = registry.drainAll();
        assertEquals(List.of(record), drained);
        assertTrue(registry.isClosed());
        assertTrue(registry.snapshots().isEmpty());
        MobRuntimeRecord later = new MobRuntimeRecord(
                UUID.randomUUID(), new MobIdentity("example:alpha", UUID.randomUUID()),
                alpha, "world");
        assertEquals(MobRuntimeRegistry.Registration.CLOSED, registry.register(later));
        registry.close();
        assertTrue(registry.isClosed());
    }

    @Test
    void limitsValidateAndExposeConservativeDefaults() {
        MobRuntimeLimits defaults = MobRuntimeLimits.defaults();
        assertEquals(256, defaults.maxActiveMobs());
        assertEquals(64, defaults.maxActivePerDefinition());
        assertEquals(128, defaults.maxActivePerWorld());
        assertEquals(32, defaults.maxPendingOperations());
        assertThrows(IllegalArgumentException.class,
                () -> new MobRuntimeLimits(0, 1, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new MobRuntimeLimits(1, 0, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new MobRuntimeLimits(1, 1, 0, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new MobRuntimeLimits(1, 1, 1, 0));
    }
}
