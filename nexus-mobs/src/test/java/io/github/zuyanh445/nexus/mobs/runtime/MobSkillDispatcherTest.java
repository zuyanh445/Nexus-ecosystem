package io.github.zuyanh445.nexus.mobs.runtime;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import io.github.zuyanh445.nexus.api.skills.SkillInvocation;
import io.github.zuyanh445.nexus.api.skills.SkillLocation;
import io.github.zuyanh445.nexus.api.skills.SkillsApi;
import io.github.zuyanh445.nexus.mobs.support.FakeSkillsApi;
import io.github.zuyanh445.nexus.mobs.support.MobTestSupport;
import io.github.zuyanh445.nexus.mobs.support.TestNexusApi;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MobSkillDispatcherTest {

    private static final SkillLocation LOCATION = new SkillLocation("world", 1.0, 64.0, 2.0, 0.0f, 0.0f);

    private static MobRuntimeRecord record() {
        MobDefinition definition = MobTestSupport.mob("example:scout");
        return new MobRuntimeRecord(
                UUID.fromString("00000000-0000-0000-0000-0000000000AA"),
                new MobIdentity("example:scout", UUID.fromString("10000000-0000-0000-0000-0000000000BB")),
                definition,
                "world");
    }

    @Test
    void registersLifecycleTriggersIdempotentlyWhenSkillsIsPresent() {
        TestNexusApi api = new TestNexusApi();
        FakeSkillsApi skills = new FakeSkillsApi();
        api.registry().register(SkillsApi.SERVICE_KEY, skills);
        MobSkillDispatcher dispatcher = new MobSkillDispatcher(api, MobTestSupport.silentLogger());
        dispatcher.registerTriggers();
        dispatcher.registerTriggers();
        assertEquals(Set.of("MOB_SPAWN", "MOB_DEATH", "MOB_PHASE_TRANSITION"),
                skills.registeredTriggers());
        dispatcher.close();
    }

    @Test
    void dispatchesMatchingSkillsInStableOrderAndBoundsPerEvent() {
        TestNexusApi api = new TestNexusApi();
        FakeSkillsApi skills = new FakeSkillsApi();
        api.registry().register(SkillsApi.SERVICE_KEY, skills);
        skills.addSkill("aaa-first", "MOB_SPAWN");
        for (int index = 0; index < 20; index++) {
            skills.addSkill(String.format("skill-%02d", index), "MOB_SPAWN");
        }
        skills.addSkill("death-skill", "MOB_DEATH");
        MobSkillDispatcher dispatcher = new MobSkillDispatcher(api, MobTestSupport.silentLogger());
        try {
            MobRuntimeRecord record = record();
            dispatcher.dispatch(MobLifecycleTrigger.MOB_SPAWN, record, record.entityId(), LOCATION, Map.of());
            List<SkillInvocation> invocations = skills.invocations();
            assertEquals(MobSkillDispatcher.MAX_SKILLS_PER_DISPATCH, invocations.size());
            List<String> skillIds = invocations.stream().map(SkillInvocation::skillId).toList();
            List<String> expected = new ArrayList<>();
            expected.add("aaa-first");
            for (int index = 0; index < 15; index++) {
                expected.add(String.format("skill-%02d", index));
            }
            assertEquals(expected, skillIds);
            for (SkillInvocation invocation : invocations) {
                assertEquals("MOB_SPAWN", invocation.trigger());
                assertEquals(record.entityId(), invocation.casterId());
                assertEquals(List.of(), invocation.targetIds());
                assertEquals(LOCATION, invocation.location());
                assertEquals("example:scout", invocation.variables().get("mob_id"));
                assertEquals(record.identity().instanceId().toString(),
                        invocation.variables().get("mob_instance_id"));
            }
        } finally {
            dispatcher.close();
        }
    }

    @Test
    void dispatchAddsPhaseVariablesAndWorksWhenSkillsAppearsLater() {
        TestNexusApi api = new TestNexusApi();
        MobSkillDispatcher dispatcher = new MobSkillDispatcher(api, MobTestSupport.silentLogger());
        try {
            MobRuntimeRecord record = record();
            MobDefinition boss = MobTestSupport.boss("example:boss", 0.5);
            MobRuntimeRecord bossRecord = new MobRuntimeRecord(
                    UUID.randomUUID(),
                    new MobIdentity("example:boss", UUID.randomUUID()),
                    boss,
                    "world");
            assertDoesNotThrow(() -> dispatcher.dispatch(
                    MobLifecycleTrigger.MOB_DEATH, record, record.entityId(), LOCATION, Map.of()));
            assertTrue(skillsInvariants(api));

            FakeSkillsApi skills = new FakeSkillsApi();
            skills.addSkill("phase-skill", "MOB_PHASE_TRANSITION");
            api.registry().register(SkillsApi.SERVICE_KEY, skills);
            dispatcher.dispatch(
                    MobLifecycleTrigger.MOB_PHASE_TRANSITION,
                    bossRecord,
                    bossRecord.entityId(),
                    LOCATION,
                    Map.of("phase", "PHASE_2", "previous_phase", "PHASE_1"));
            assertTrue(skills.registeredTriggers().containsAll(
                    Set.of("MOB_SPAWN", "MOB_DEATH", "MOB_PHASE_TRANSITION")));
            List<SkillInvocation> invocations = skills.invocations();
            assertEquals(1, invocations.size());
            SkillInvocation invocation = invocations.get(0);
            assertEquals("phase-skill", invocation.skillId());
            assertEquals("MOB_PHASE_TRANSITION", invocation.trigger());
            assertEquals(bossRecord.entityId(), invocation.casterId());
            assertEquals("example:boss", invocation.variables().get("mob_id"));
            assertEquals(bossRecord.identity().instanceId().toString(),
                    invocation.variables().get("mob_instance_id"));
            assertEquals("PHASE_2", invocation.variables().get("phase"));
            assertEquals("PHASE_1", invocation.variables().get("previous_phase"));
        } finally {
            dispatcher.close();
        }
    }

    private static boolean skillsInvariants(TestNexusApi api) {
        return api.registry().find(SkillsApi.SERVICE_KEY).isEmpty();
    }

    @Test
    void invokeAndTriggerFailuresAreContainedAndCloseStopsDispatch() {
        TestNexusApi api = new TestNexusApi();
        FakeSkillsApi skills = new FakeSkillsApi();
        skills.failInvoke = true;
        skills.failTriggerRegistration = true;
        skills.addSkill("on-spawn", "MOB_SPAWN");
        api.registry().register(SkillsApi.SERVICE_KEY, skills);
        MobSkillDispatcher dispatcher = new MobSkillDispatcher(api, MobTestSupport.silentLogger());
        try {
            MobRuntimeRecord record = record();
            assertDoesNotThrow(() -> dispatcher.dispatch(
                    MobLifecycleTrigger.MOB_SPAWN, record, record.entityId(), LOCATION, Map.of()));
            assertEquals(1, skills.invocations().size());

            dispatcher.close();
            dispatcher.dispatch(
                    MobLifecycleTrigger.MOB_SPAWN, record, record.entityId(), LOCATION, Map.of());
            assertEquals(1, skills.invocations().size());
            dispatcher.registerTriggers();
            assertTrue(skills.registeredTriggers().isEmpty());
        } finally {
            dispatcher.close();
        }
    }

    @Test
    void nullArgumentsAreRejectedWhenSkillsIsPresent() {
        TestNexusApi api = new TestNexusApi();
        FakeSkillsApi skills = new FakeSkillsApi();
        api.registry().register(SkillsApi.SERVICE_KEY, skills);
        MobSkillDispatcher dispatcher = new MobSkillDispatcher(api, MobTestSupport.silentLogger());
        try {
            assertThrows(NullPointerException.class, () -> dispatcher.dispatch(
                    null, record(), null, LOCATION, Map.of()));
            assertThrows(NullPointerException.class, () -> dispatcher.dispatch(
                    MobLifecycleTrigger.MOB_SPAWN, null, null, LOCATION, Map.of()));
            assertThrows(NullPointerException.class, () -> dispatcher.dispatch(
                    MobLifecycleTrigger.MOB_SPAWN, record(), null, LOCATION, null));
        } finally {
            dispatcher.close();
        }
    }
}
