package io.github.zuyanh445.nexus.skills.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.skills.SkillContext;
import io.github.zuyanh445.nexus.api.skills.SkillExecutionResult;
import io.github.zuyanh445.nexus.api.skills.SkillExecutionResult.Status;
import io.github.zuyanh445.nexus.api.skills.SkillInvocation;
import io.github.zuyanh445.nexus.api.skills.SkillLimits;
import io.github.zuyanh445.nexus.api.skills.SkillLoadResult;
import io.github.zuyanh445.nexus.api.skills.SkillLocation;
import io.github.zuyanh445.nexus.api.skills.SkillTarget;
import io.github.zuyanh445.nexus.skills.support.FakeTarget;
import io.github.zuyanh445.nexus.skills.support.SkillTestFixture;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SkillEngineExecutionTest {

    @TempDir
    Path tempDir;

    private static final SkillLocation ORIGIN = new SkillLocation("world", 0.0, 64.0, 0.0, 0.0f, 0.0f);

    private static void load(SkillTestFixture fixture, String yaml) throws Exception {
        fixture.write("skills.yml", yaml);
        SkillLoadResult result = fixture.reload();
        assertTrue(result.success(), () -> "errors: " + result.errors());
    }

    @Test
    void invokesLoadedSkillThroughPublicApi() throws Exception {
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir)) {
            FakeTarget player = new FakeTarget("alice", true, true, ORIGIN);
            fixture.env.add(player);
            load(fixture, """
                    schema-version: 1
                    skills:
                      greet:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: MESSAGE
                            text: Hello
                    """);
            SkillLoadResult reload = fixture.reload();
            assertTrue(reload.success());
            assertEquals(1, reload.skillCount());
            assertEquals(1, fixture.engine.skills().size());
            assertEquals("greet", fixture.engine.skill("greet").orElseThrow().id());
            assertTrue(fixture.engine.skill("missing").isEmpty());
            assertEquals(List.of("MANUAL"), List.copyOf(fixture.engine.triggers().names()));
            assertTrue(fixture.engine.actions().isRegistered("DAMAGE"));
            assertTrue(fixture.engine.conditions().isRegistered("CHANCE"));
            assertTrue(fixture.engine.targets().isRegistered("SELF"));

            SkillExecutionResult result = fixture.invoke(
                    new SkillInvocation("greet", player.id(), List.of(), ORIGIN));
            assertEquals(Status.SUCCESS, result.status());
            assertTrue(result.successful());
            assertEquals("greet", result.skillId());
            assertEquals(1, result.actionsExecuted());
            assertEquals(1, result.targetsSelected());
            assertEquals(0, result.chainDepth());
            assertNull(result.message());
            assertNotNull(result.executionId());
            assertEquals(List.of("message:alice:Hello"), fixture.env.calls());
        }
    }

    @Test
    void executesAllBuiltInActions() throws Exception {
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir)) {
            FakeTarget player = new FakeTarget("hero", true, true, ORIGIN).health(10.0);
            fixture.env.add(player);
            load(fixture, """
                    schema-version: 1
                    skills:
                      everything:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: MESSAGE
                            text: hi
                          - type: DAMAGE
                            amount: 3
                          - type: HEAL
                            amount: 1
                          - type: POTION
                            effect: speed
                            duration: 100
                            amplifier: 1
                          - type: PARTICLE
                            particle: flame
                            count: 2
                            offset-x: 0.5
                            offset-y: 0.5
                            offset-z: 0.5
                            speed: 0.1
                          - type: SOUND
                            sound: entity.player.levelup
                            volume: 0.8
                            pitch: 1.2
                          - type: TELEPORT
                            offset-x: 1
                            offset-y: 2
                            offset-z: 3
                    """);
            SkillExecutionResult result = fixture.invoke(
                    new SkillInvocation("everything", player.id(), List.of(), ORIGIN));
            assertEquals(Status.SUCCESS, result.status(), result::message);
            assertEquals(7, result.actionsExecuted());
            assertEquals(1, result.targetsSelected());
            assertEquals(8.0, player.health());
            assertEquals(ORIGIN.offset(1.0, 2.0, 3.0), player.location());
            assertEquals(List.of(
                    "message:hero:hi",
                    "damage:hero:3.0",
                    "heal:hero:1.0",
                    "potion:hero:speed:100:1",
                    "particle:FLAME:2:world:0.0,64.0,0.0:0.5,0.5,0.5:0.1",
                    "sound:entity.player.levelup:0.8:1.2:world:0.0,64.0,0.0",
                    "teleport:hero:world:1.0,66.0,3.0"), fixture.env.calls());
        }
    }

    @Test
    void rejectsUnknownSkillAndTriggerMismatch() throws Exception {
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir)) {
            FakeTarget player = new FakeTarget("alice", true, true, ORIGIN);
            fixture.env.add(player);
            load(fixture, """
                    schema-version: 1
                    skills:
                      greet:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: MESSAGE
                            text: hi
                    """);
            SkillExecutionResult unknown = fixture.invoke(
                    new SkillInvocation("missing", player.id(), List.of(), ORIGIN));
            assertEquals(Status.FAILED, unknown.status());
            assertTrue(unknown.message().contains("Unknown skill 'missing'"));

            fixture.engine.triggers().register("CUSTOM");
            SkillExecutionResult mismatch = fixture.invoke(
                    new SkillInvocation("greet", "CUSTOM", player.id(), List.of(), ORIGIN, Map.of()));
            assertEquals(Status.FAILED, mismatch.status());
            assertTrue(mismatch.message().contains("uses trigger MANUAL"));
            assertTrue(fixture.env.calls().isEmpty());

            SkillExecutionResult unknownTrigger = fixture.invoke(
                    new SkillInvocation("greet", "UNREGISTERED", player.id(), List.of(), ORIGIN, Map.of()));
            assertEquals(Status.FAILED, unknownTrigger.status());
            assertTrue(unknownTrigger.message().contains("Unknown trigger 'UNREGISTERED'"));
        }
    }

    @Test
    void evaluatesConditionsAndChanceDeterministically() throws Exception {
        try (SkillTestFixture fixture = SkillTestFixture.create(
                tempDir, SkillLimits.defaults(), new Random(1234L))) {
            FakeTarget player = new FakeTarget("alice", true, true, ORIGIN);
            fixture.env.add(player);
            load(fixture, """
                    schema-version: 1
                    skills:
                      never:
                        trigger: MANUAL
                        target: SELF
                        conditions:
                          - type: CHANCE
                            chance: 0
                        actions:
                          - type: MESSAGE
                            text: never
                      always:
                        trigger: MANUAL
                        target: SELF
                        conditions:
                          - type: CHANCE
                            chance: 1
                          - type: ALWAYS
                        actions:
                          - type: MESSAGE
                            text: always
                      half:
                        trigger: MANUAL
                        target: SELF
                        conditions:
                          - type: CHANCE
                            chance: 0.5
                        actions:
                          - type: MESSAGE
                            text: half
                    """);
            SkillExecutionResult never = fixture.invoke(
                    new SkillInvocation("never", player.id(), List.of(), ORIGIN));
            assertEquals(Status.SKIPPED, never.status());
            assertEquals("Conditions not met", never.message());
            assertEquals(0, never.actionsExecuted());

            SkillExecutionResult always = fixture.invoke(
                    new SkillInvocation("always", player.id(), List.of(), ORIGIN));
            assertEquals(Status.SUCCESS, always.status());
            assertEquals(List.of("message:alice:always"), fixture.env.calls());

            boolean expectedHalf = new Random(1234L).nextDouble() < 0.5;
            SkillExecutionResult half = fixture.invoke(
                    new SkillInvocation("half", player.id(), List.of(), ORIGIN));
            assertEquals(expectedHalf ? Status.SUCCESS : Status.SKIPPED, half.status());
            assertEquals(expectedHalf, half.actionsExecuted() == 1);
        }
    }

    @Test
    void evaluatesTargetExistsAndHealthConditions() throws Exception {
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir)) {
            FakeTarget enemy = new FakeTarget("zombie", false, true, ORIGIN).health(10.0);
            fixture.env.add(enemy);
            load(fixture, """
                    schema-version: 1
                    skills:
                      below:
                        trigger: MANUAL
                        target: TARGET
                        conditions:
                          - type: TARGET_EXISTS
                          - type: HEALTH_BELOW
                            health: 15
                        actions:
                          - type: DAMAGE
                            amount: 1
                      above:
                        trigger: MANUAL
                        target: TARGET
                        conditions:
                          - type: HEALTH_ABOVE
                            health: 15
                        actions:
                          - type: DAMAGE
                            amount: 1
                      above-pass:
                        trigger: MANUAL
                        target: TARGET
                        conditions:
                          - type: HEALTH_ABOVE
                            health: 5
                        actions:
                          - type: DAMAGE
                            amount: 1
                      exists:
                        trigger: MANUAL
                        target: TARGET
                        conditions:
                          - type: TARGET_EXISTS
                        actions:
                          - type: DAMAGE
                            amount: 1
                    """);
            SkillExecutionResult below = fixture.invoke(
                    new SkillInvocation("below", null, List.of(enemy.id()), ORIGIN));
            assertEquals(Status.SUCCESS, below.status());
            assertEquals(1, below.targetsSelected());
            assertEquals(9.0, enemy.health());

            SkillExecutionResult above = fixture.invoke(
                    new SkillInvocation("above", null, List.of(enemy.id()), ORIGIN));
            assertEquals(Status.SKIPPED, above.status());

            SkillExecutionResult abovePass = fixture.invoke(
                    new SkillInvocation("above-pass", null, List.of(enemy.id()), ORIGIN));
            assertEquals(Status.SUCCESS, abovePass.status());
            assertEquals(8.0, enemy.health());

            SkillExecutionResult noTarget = fixture.invoke(
                    new SkillInvocation("exists", null, List.of(UUID.randomUUID()), ORIGIN));
            assertEquals(Status.SKIPPED, noTarget.status());
            assertEquals(0, noTarget.targetsSelected());
            assertEquals(2, fixture.env.calls().stream().filter(call -> call.startsWith("damage:")).count());
        }
    }

    @Test
    void selectorsResolveSelfTargetAndNearbyTargets() throws Exception {
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir)) {
            FakeTarget caster = new FakeTarget("caster", true, true, ORIGIN);
            FakeTarget nearbyZombie = new FakeTarget("zombie", false, true,
                    new SkillLocation("world", 2.0, 64.0, 0.0, 0.0f, 0.0f));
            FakeTarget nearbyPlayer = new FakeTarget("bob", true, true,
                    new SkillLocation("world", 3.0, 64.0, 0.0, 0.0f, 0.0f));
            FakeTarget farZombie = new FakeTarget("far", false, true,
                    new SkillLocation("world", 20.0, 64.0, 0.0, 0.0f, 0.0f));
            fixture.env.add(caster);
            fixture.env.add(nearbyZombie);
            fixture.env.add(nearbyPlayer);
            fixture.env.add(farZombie);
            load(fixture, """
                    schema-version: 1
                    skills:
                      self:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: HEAL
                            amount: 1
                      target:
                        trigger: MANUAL
                        target: TARGET
                        actions:
                          - type: DAMAGE
                            amount: 1
                      nearby:
                        trigger: MANUAL
                        target: NEARBY_ENTITIES
                        target-options:
                          radius: 5
                          limit: 10
                        actions:
                          - type: DAMAGE
                            amount: 1
                      nearby-players:
                        trigger: MANUAL
                        target: PLAYERS_NEARBY
                        target-options:
                          radius: 5
                          limit: 10
                        actions:
                          - type: DAMAGE
                            amount: 1
                    """);
            caster.health(10.0);

            SkillExecutionResult self = fixture.invoke(
                    new SkillInvocation("self", caster.id(), List.of(), ORIGIN));
            assertEquals(Status.SUCCESS, self.status());
            assertEquals(1, self.targetsSelected());
            assertEquals(11.0, caster.health());

            fixture.env.clearCalls();
            SkillExecutionResult target = fixture.invoke(
                    new SkillInvocation("target", null, List.of(farZombie.id()), ORIGIN));
            assertEquals(Status.SUCCESS, target.status());
            assertEquals(1, target.targetsSelected());
            assertEquals(List.of("damage:far:1.0"), fixture.env.calls());

            fixture.env.clearCalls();
            SkillExecutionResult nearby = fixture.invoke(
                    new SkillInvocation("nearby", caster.id(), List.of(), ORIGIN));
            assertEquals(Status.SUCCESS, nearby.status());
            assertEquals(2, nearby.targetsSelected());
            assertEquals(List.of("damage:zombie:1.0", "damage:bob:1.0"), fixture.env.calls());

            fixture.env.clearCalls();
            SkillExecutionResult nearbyPlayers = fixture.invoke(
                    new SkillInvocation("nearby-players", caster.id(), List.of(), ORIGIN));
            assertEquals(Status.SUCCESS, nearbyPlayers.status());
            assertEquals(1, nearbyPlayers.targetsSelected());
            assertEquals(List.of("damage:bob:1.0"), fixture.env.calls());
        }
    }

    @Test
    void enforcesTargetCountLimitForConfigAndCustomSelectors() throws Exception {
        SkillLimits limits = new SkillLimits(8, 64, 2, 128, 1200L);
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir, limits, new Random(1L))) {
            FakeTarget caster = new FakeTarget("caster", true, true, ORIGIN);
            List<SkillTarget> allTargets = List.of(
                    caster,
                    new FakeTarget("one", false, true, new SkillLocation("world", 1.0, 64.0, 0.0, 0.0f, 0.0f)),
                    new FakeTarget("two", false, true, new SkillLocation("world", 2.0, 64.0, 0.0, 0.0f, 0.0f)),
                    new FakeTarget("three", false, true, new SkillLocation("world", 3.0, 64.0, 0.0, 0.0f, 0.0f)));
            fixture.env.add(caster);
            for (SkillTarget target : allTargets) {
                fixture.env.add((FakeTarget) target);
            }
            fixture.engine.targets().register("FLOOD", (config, l) -> context -> allTargets);
            load(fixture, """
                    schema-version: 1
                    skills:
                      nearby:
                        trigger: MANUAL
                        target: NEARBY_ENTITIES
                        target-options:
                          radius: 10
                          limit: 2
                        actions:
                          - type: DAMAGE
                            amount: 1
                      flood:
                        trigger: MANUAL
                        target: FLOOD
                        actions:
                          - type: DAMAGE
                            amount: 1
                    """);
            SkillExecutionResult nearby = fixture.invoke(
                    new SkillInvocation("nearby", caster.id(), List.of(), ORIGIN));
            assertEquals(Status.SUCCESS, nearby.status());
            assertEquals(2, nearby.targetsSelected());
            assertEquals(2, fixture.env.calls().size());

            fixture.env.clearCalls();
            SkillExecutionResult flood = fixture.invoke(
                    new SkillInvocation("flood", caster.id(), List.of(), ORIGIN));
            assertEquals(Status.SUCCESS, flood.status());
            assertEquals(2, flood.targetsSelected());
            assertEquals(2, fixture.env.calls().size());
        }
    }

    @Test
    void explicitTargetCountAtLimitSucceedsAndPreservesDeduplication() throws Exception {
        SkillLimits limits = new SkillLimits(8, 64, 2, 128, 1200L);
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir, limits, new Random(1L))) {
            FakeTarget first = new FakeTarget("one", false, true, ORIGIN);
            FakeTarget second = new FakeTarget("two", false, true, ORIGIN);
            fixture.env.add(first);
            fixture.env.add(second);
            load(fixture, """
                    schema-version: 1
                    skills:
                      strike:
                        trigger: MANUAL
                        target: TARGET
                        actions:
                          - type: DAMAGE
                            amount: 1
                    """);

            SkillExecutionResult atLimit = fixture.invoke(
                    new SkillInvocation("strike", null, List.of(first.id(), second.id()), ORIGIN));
            assertEquals(Status.SUCCESS, atLimit.status(), atLimit::message);
            assertEquals(2, atLimit.targetsSelected());
            assertEquals(1, atLimit.actionsExecuted());
            assertEquals(2, fixture.env.findTargetCalls());
            assertEquals(List.of("damage:one:1.0", "damage:two:1.0"), fixture.env.calls());

            fixture.env.clearCalls();
            fixture.env.clearFindTargetCalls();
            SkillExecutionResult deduped = fixture.invoke(
                    new SkillInvocation("strike", null, List.of(first.id(), first.id()), ORIGIN));
            assertEquals(Status.SUCCESS, deduped.status(), deduped::message);
            assertEquals(1, deduped.targetsSelected());
            assertEquals(List.of("damage:one:1.0"), fixture.env.calls());

            fixture.env.clearCalls();
            fixture.env.clearFindTargetCalls();
            SkillExecutionResult withMissing = fixture.invoke(
                    new SkillInvocation("strike", null, List.of(second.id(), UUID.randomUUID()), ORIGIN));
            assertEquals(Status.SUCCESS, withMissing.status(), withMissing::message);
            assertEquals(1, withMissing.targetsSelected());
            assertEquals(List.of("damage:two:1.0"), fixture.env.calls());
        }
    }

    @Test
    void explicitTargetCountAboveLimitFailsWithoutResolvingTargets() throws Exception {
        SkillLimits limits = new SkillLimits(8, 64, 2, 128, 1200L);
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir, limits, new Random(1L))) {
            FakeTarget caster = new FakeTarget("caster", true, true, ORIGIN);
            FakeTarget first = new FakeTarget("one", false, true, ORIGIN);
            FakeTarget second = new FakeTarget("two", false, true, ORIGIN);
            FakeTarget third = new FakeTarget("three", false, true, ORIGIN);
            fixture.env.add(caster);
            fixture.env.add(first);
            fixture.env.add(second);
            fixture.env.add(third);
            load(fixture, """
                    schema-version: 1
                    skills:
                      strike:
                        trigger: MANUAL
                        cooldown-ticks: 40
                        target: TARGET
                        actions:
                          - type: DAMAGE
                            amount: 1
                    """);

            SkillExecutionResult oversized = fixture.invoke(new SkillInvocation(
                    "oversized-1", "strike", "MANUAL", caster.id(),
                    List.of(first.id(), second.id(), third.id()), ORIGIN, Map.of()));
            assertEquals(Status.FAILED, oversized.status());
            assertTrue(oversized.message().contains("Explicit target limit exceeded"));
            assertTrue(oversized.message().contains("maximum 2"));
            assertTrue(oversized.message().contains("got 3"));
            assertEquals(0, oversized.actionsExecuted());
            assertEquals(0, oversized.targetsSelected());
            assertEquals(0, fixture.env.findTargetCalls());
            assertTrue(fixture.env.calls().isEmpty());
            assertFalse(fixture.engine.cancelExecution("oversized-1"));

            SkillExecutionResult oversizedDuplicates = fixture.invoke(new SkillInvocation(
                    "oversized-dup", "strike", "MANUAL", caster.id(),
                    List.of(first.id(), first.id(), first.id()), ORIGIN, Map.of()));
            assertEquals(Status.FAILED, oversizedDuplicates.status());
            assertEquals(0, fixture.env.findTargetCalls());
            assertFalse(fixture.engine.cancelExecution("oversized-dup"));

            // Reusing the rejected execution ID succeeds, confirming cleanup and no cooldown set.
            SkillExecutionResult reused = fixture.invoke(new SkillInvocation(
                    "oversized-1", "strike", "MANUAL", caster.id(),
                    List.of(first.id(), second.id()), ORIGIN, Map.of()));
            assertEquals(Status.SUCCESS, reused.status(), reused::message);
            assertEquals(2, reused.targetsSelected());
            assertEquals(List.of("damage:one:1.0", "damage:two:1.0"), fixture.env.calls());
        }
    }

    @Test
    void targetSelectorAndChainRemainConsistentWithinLimit() throws Exception {
        SkillLimits limits = new SkillLimits(8, 64, 2, 128, 1200L);
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir, limits, new Random(1L))) {
            FakeTarget first = new FakeTarget("one", false, true,
                    new SkillLocation("world", 1.0, 64.0, 0.0, 0.0f, 0.0f));
            FakeTarget second = new FakeTarget("two", false, true,
                    new SkillLocation("world", 2.0, 64.0, 0.0, 0.0f, 0.0f));
            FakeTarget third = new FakeTarget("three", false, true,
                    new SkillLocation("world", 3.0, 64.0, 0.0, 0.0f, 0.0f));
            fixture.env.add(first);
            fixture.env.add(second);
            fixture.env.add(third);
            load(fixture, """
                    schema-version: 1
                    skills:
                      parent-target:
                        trigger: MANUAL
                        target: TARGET
                        actions:
                          - type: DAMAGE
                            amount: 2
                          - type: CHAIN
                            skill: child-target
                      parent-nearby:
                        trigger: MANUAL
                        target: NEARBY_ENTITIES
                        target-options:
                          radius: 10
                          limit: 2
                        actions:
                          - type: DAMAGE
                            amount: 1
                          - type: CHAIN
                            skill: child-target
                      child-target:
                        trigger: MANUAL
                        target: TARGET
                        actions:
                          - type: HEAL
                            amount: 1
                    """);

            SkillExecutionResult fromTarget = fixture.invoke(
                    new SkillInvocation("parent-target", null, List.of(first.id(), second.id()), ORIGIN));
            assertEquals(Status.SUCCESS, fromTarget.status(), fromTarget::message);
            assertEquals(2, fromTarget.targetsSelected());
            assertEquals(3, fromTarget.actionsExecuted());
            assertEquals(1, fromTarget.chainDepth());
            assertEquals(List.of(
                    "damage:one:2.0",
                    "damage:two:2.0",
                    "heal:one:1.0",
                    "heal:two:1.0"), fixture.env.calls());

            fixture.env.clearCalls();
            SkillExecutionResult fromNearby = fixture.invoke(
                    new SkillInvocation("parent-nearby", null, List.of(), ORIGIN));
            assertEquals(Status.SUCCESS, fromNearby.status(), fromNearby::message);
            assertEquals(2, fromNearby.targetsSelected());
            assertEquals(3, fromNearby.actionsExecuted());
            assertEquals(1, fromNearby.chainDepth());
            assertEquals(List.of(
                    "damage:one:1.0",
                    "damage:two:1.0",
                    "heal:one:1.0",
                    "heal:two:1.0"), fixture.env.calls());
        }
    }

    @Test
    void actionFailureStopsExecutionAndReportsFailure() throws Exception {
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir)) {
            FakeTarget player = new FakeTarget("alice", true, true, ORIGIN);
            fixture.env.add(player);
            fixture.engine.actions().register("BOOM", (config, limits) -> context -> {
                throw new IllegalStateException("boom");
            });
            load(fixture, """
                    schema-version: 1
                    skills:
                      explode:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: BOOM
                          - type: MESSAGE
                            text: never
                    """);
            SkillExecutionResult result = fixture.invoke(
                    new SkillInvocation("explode", player.id(), List.of(), ORIGIN));
            assertEquals(Status.FAILED, result.status());
            assertTrue(result.message().contains("boom"));
            assertEquals(0, result.actionsExecuted());
            assertTrue(fixture.env.calls().isEmpty());
        }
    }

    @Test
    void exposesContextMetadataAndVariablesToCustomAction() throws Exception {
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir)) {
            FakeTarget player = new FakeTarget("alice", true, true, ORIGIN);
            fixture.env.add(player);
            AtomicReference<SkillContext> captured = new AtomicReference<>();
            fixture.engine.actions().register("CAPTURE", (config, limits) -> captured::set);
            load(fixture, """
                    schema-version: 1
                    skills:
                      inspect:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: CAPTURE
                    """);
            SkillLocation invocationLocation = new SkillLocation("world", 5.0, 70.0, 2.0, 90.0f, 10.0f);
            SkillInvocation invocation = new SkillInvocation(
                    "custom-exec-1", "inspect", "MANUAL", player.id(), List.of(), invocationLocation,
                    Map.of("power", 5, "label", "x", "enabled", true));
            SkillExecutionResult result = fixture.invoke(invocation);
            assertEquals(Status.SUCCESS, result.status(), result::message);
            assertEquals("custom-exec-1", result.executionId());

            SkillContext context = captured.get();
            assertNotNull(context);
            assertEquals("custom-exec-1", context.executionId());
            assertEquals("inspect", context.skillId());
            assertEquals("MANUAL", context.trigger());
            assertEquals(0, context.chainDepth());
            assertEquals(player.id(), context.caster().orElseThrow().id());
            assertEquals(1, context.targets().size());
            assertEquals(invocationLocation, context.location());
            assertEquals(Map.of("power", 5, "label", "x", "enabled", true), context.variables());
            assertNotNull(context.environment());
            assertNotNull(context.random());

            assertThrows(IllegalArgumentException.class, () -> new SkillInvocation(
                    null, "inspect", "MANUAL", null, List.of(), invocationLocation,
                    Map.of("bad", new Object())));
            assertThrows(IllegalArgumentException.class, () -> new SkillInvocation(
                    null, "inspect", "manual", null, List.of(), invocationLocation, Map.of()));
            assertThrows(IllegalArgumentException.class, () -> new SkillInvocation(
                    null, "Bad ID", "MANUAL", null, List.of(), invocationLocation, Map.of()));
            assertThrows(IllegalArgumentException.class, () -> new SkillInvocation(
                    "bad id!", "inspect", "MANUAL", null, List.of(), invocationLocation, Map.of()));
        }
    }

    @Test
    void enforcesActionLimitAcrossChainedActions() throws Exception {
        SkillLimits limits = new SkillLimits(8, 3, 32, 128, 1200L);
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir, limits, new Random(1L))) {
            FakeTarget player = new FakeTarget("alice", true, true, ORIGIN);
            fixture.env.add(player);
            load(fixture, """
                    schema-version: 1
                    skills:
                      first:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: MESSAGE
                            text: first
                          - type: CHAIN
                            skill: second
                      second:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: MESSAGE
                            text: second-one
                          - type: MESSAGE
                            text: second-two
                    """);
            SkillExecutionResult result = fixture.invoke(
                    new SkillInvocation("first", player.id(), List.of(), ORIGIN));
            assertEquals(Status.FAILED, result.status());
            assertTrue(result.message().contains("Action limit exceeded"));
            assertEquals(3, result.actionsExecuted());
            assertEquals(1, result.chainDepth());
            assertEquals(List.of("message:alice:first", "message:alice:second-one"), fixture.env.calls());
        }
    }

    @Test
    void enforcesChainDepthAndDetectsRecursiveChains() throws Exception {
        SkillLimits limits = new SkillLimits(2, 64, 32, 128, 1200L);
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir, limits, new Random(1L))) {
            FakeTarget player = new FakeTarget("alice", true, true, ORIGIN);
            fixture.env.add(player);
            load(fixture, """
                    schema-version: 1
                    skills:
                      a:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: CHAIN
                            skill: b
                      b:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: CHAIN
                            skill: c
                      c:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: CHAIN
                            skill: d
                      d:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: MESSAGE
                            text: d
                      loop:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: CHAIN
                            skill: loop
                      x:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: CHAIN
                            skill: y
                      y:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: CHAIN
                            skill: x
                    """);
            SkillExecutionResult depth = fixture.invoke(
                    new SkillInvocation("a", player.id(), List.of(), ORIGIN));
            assertEquals(Status.FAILED, depth.status());
            assertTrue(depth.message().contains("Chain depth limit exceeded (maximum 2)"));
            assertEquals(2, depth.chainDepth());

            SkillExecutionResult selfLoop = fixture.invoke(
                    new SkillInvocation("loop", player.id(), List.of(), ORIGIN));
            assertEquals(Status.FAILED, selfLoop.status());
            assertTrue(selfLoop.message().contains("Recursive skill chain detected"));
            assertTrue(selfLoop.message().contains("loop -> loop"));

            SkillExecutionResult mutualLoop = fixture.invoke(
                    new SkillInvocation("x", player.id(), List.of(), ORIGIN));
            assertEquals(Status.FAILED, mutualLoop.status());
            assertTrue(mutualLoop.message().contains("Recursive skill chain detected"));
            assertTrue(mutualLoop.message().contains("x -> y -> x"));
        }
    }

    @Test
    void successfulChainSharesBudgetAndReportsDepth() throws Exception {
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir)) {
            FakeTarget player = new FakeTarget("alice", true, true, ORIGIN);
            fixture.env.add(player);
            load(fixture, """
                    schema-version: 1
                    skills:
                      start:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: SOUND
                            sound: entity.player.levelup
                          - type: CHAIN
                            skill: finish
                      finish:
                        trigger: MANUAL
                        target: SELF
                        conditions:
                          - type: ALWAYS
                        actions:
                          - type: MESSAGE
                            text: done
                    """);
            SkillExecutionResult result = fixture.invoke(
                    new SkillInvocation("start", player.id(), List.of(), ORIGIN));
            assertEquals(Status.SUCCESS, result.status(), result::message);
            assertEquals(3, result.actionsExecuted());
            assertEquals(1, result.chainDepth());
            assertEquals(List.of(
                    "sound:entity.player.levelup:1.0:1.0:world:0.0,64.0,0.0",
                    "message:alice:done"), fixture.env.calls());
        }
    }

    @Test
    void enforcesCooldownPerCaster() throws Exception {
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir)) {
            FakeTarget alice = new FakeTarget("alice", true, true, ORIGIN);
            FakeTarget bob = new FakeTarget("bob", true, true, ORIGIN);
            fixture.env.add(alice);
            fixture.env.add(bob);
            load(fixture, """
                    schema-version: 1
                    skills:
                      zap:
                        trigger: MANUAL
                        cooldown-ticks: 20
                        target: SELF
                        actions:
                          - type: SOUND
                            sound: entity.lightning_bolt.thunder
                    """);
            SkillExecutionResult first = fixture.invoke(
                    new SkillInvocation("zap", alice.id(), List.of(), ORIGIN));
            assertEquals(Status.SUCCESS, first.status());

            SkillExecutionResult second = fixture.invoke(
                    new SkillInvocation("zap", alice.id(), List.of(), ORIGIN));
            assertEquals(Status.SKIPPED, second.status());
            assertTrue(second.message().contains("cooldown"));

            SkillExecutionResult otherCaster = fixture.invoke(
                    new SkillInvocation("zap", bob.id(), List.of(), ORIGIN));
            assertEquals(Status.SUCCESS, otherCaster.status());

            fixture.scheduler.advanceTicks(19);
            SkillExecutionResult stillCooling = fixture.invoke(
                    new SkillInvocation("zap", alice.id(), List.of(), ORIGIN));
            assertEquals(Status.SKIPPED, stillCooling.status());

            fixture.scheduler.advanceTicks(1);
            SkillExecutionResult ready = fixture.invoke(
                    new SkillInvocation("zap", alice.id(), List.of(), ORIGIN));
            assertEquals(Status.SUCCESS, ready.status());
            assertEquals(3, fixture.env.calls().size());
        }
    }

    @Test
    void missingCasterWithoutLocationFailsSafely() throws Exception {
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir)) {
            load(fixture, """
                    schema-version: 1
                    skills:
                      ping:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: SOUND
                            sound: entity.player.levelup
                    """);
            SkillExecutionResult result = fixture.invoke(
                    new SkillInvocation("ping", null, List.of(), null));
            assertEquals(Status.FAILED, result.status());
            assertTrue(result.message().contains("No execution location"));
            assertFalse(result.successful());
        }
    }
}
