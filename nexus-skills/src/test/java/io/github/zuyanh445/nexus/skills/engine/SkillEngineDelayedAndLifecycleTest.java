package io.github.zuyanh445.nexus.skills.engine;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.skills.SkillExecutionResult;
import io.github.zuyanh445.nexus.api.skills.SkillExecutionResult.Status;
import io.github.zuyanh445.nexus.api.skills.SkillInvocation;
import io.github.zuyanh445.nexus.api.skills.SkillLimits;
import io.github.zuyanh445.nexus.api.skills.SkillLoadResult;
import io.github.zuyanh445.nexus.api.skills.SkillLocation;
import io.github.zuyanh445.nexus.api.skills.SkillsApi;
import io.github.zuyanh445.nexus.skills.support.FakeEnvironment;
import io.github.zuyanh445.nexus.skills.support.FakeScheduler;
import io.github.zuyanh445.nexus.skills.support.FakeTarget;
import io.github.zuyanh445.nexus.skills.support.SkillTestFixture;
import io.github.zuyanh445.nexus.skills.support.TestNexusApi;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SkillEngineDelayedAndLifecycleTest {

    @TempDir
    Path tempDir;

    private static final SkillLocation ORIGIN = new SkillLocation("world", 0.0, 64.0, 0.0, 0.0f, 0.0f);

    private static final String DELAYED_SKILL = """
            schema-version: 1
            skills:
              delayed:
                trigger: MANUAL
                target: SELF
                actions:
                  - type: SOUND
                    sound: entity.player.levelup
                  - type: DELAY
                    ticks: 10
                  - type: PARTICLE
                    particle: flame
                    count: 1
            """;

    private static void load(SkillTestFixture fixture, String yaml) throws Exception {
        fixture.write("skills.yml", yaml);
        SkillLoadResult result = fixture.reload();
        assertTrue(result.success(), () -> "errors: " + result.errors());
    }

    @Test
    void delaySchedulesWithoutBlockingAndRunsRemainingActions() throws Exception {
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir)) {
            load(fixture, DELAYED_SKILL);
            CompletableFuture<SkillExecutionResult> future = fixture.engine.invoke(
                    new SkillInvocation("delayed", null, List.of(), ORIGIN));
            assertFalse(future.isDone());
            assertEquals(1, fixture.scheduler.pendingTaskCount());
            assertEquals(List.of("sound:entity.player.levelup:1.0:1.0:world:0.0,64.0,0.0"),
                    fixture.env.calls());

            fixture.scheduler.advanceTicks(9);
            assertFalse(future.isDone());
            assertEquals(1, fixture.env.calls().size());

            fixture.scheduler.advanceTicks(1);
            SkillExecutionResult result = future.get(5, SECONDS);
            assertEquals(Status.SUCCESS, result.status(), result::message);
            assertEquals(3, result.actionsExecuted());
            assertEquals(0, result.targetsSelected());
            assertEquals(0, fixture.scheduler.pendingTaskCount());
            assertEquals(2, fixture.env.calls().size());
            assertTrue(fixture.env.calls().get(1).startsWith("particle:FLAME:1:world:0.0,64.0,0.0"));
        }
    }

    @Test
    void cancelDelayedExecutionPreventsRemainingActions() throws Exception {
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir)) {
            load(fixture, DELAYED_SKILL);
            CompletableFuture<SkillExecutionResult> future = fixture.engine.invoke(
                    new SkillInvocation("cancel-me", "delayed", "MANUAL", null, List.of(), ORIGIN, java.util.Map.of()));
            assertFalse(future.isDone());
            assertTrue(fixture.engine.cancelExecution("cancel-me"));
            SkillExecutionResult result = future.get(5, SECONDS);
            assertEquals(Status.CANCELLED, result.status());
            assertEquals("Cancelled by request", result.message());
            assertEquals(2, result.actionsExecuted());
            assertEquals("cancel-me", result.executionId());

            fixture.scheduler.advanceTicks(10);
            assertEquals(1, fixture.env.calls().size());
            assertFalse(fixture.env.calls().stream().anyMatch(call -> call.startsWith("particle:")));
            assertFalse(fixture.engine.cancelExecution("cancel-me"));
        }
    }

    @Test
    void enforcesPendingDelayedTaskLimit() throws Exception {
        SkillLimits limits = new SkillLimits(8, 64, 32, 1, 1200L);
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir, limits, new Random(1L))) {
            load(fixture, """
                    schema-version: 1
                    skills:
                      delayed:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: DELAY
                            ticks: 5
                          - type: SOUND
                            sound: entity.player.levelup
                    """);
            CompletableFuture<SkillExecutionResult> first = fixture.engine.invoke(
                    new SkillInvocation("first-run", "delayed", "MANUAL", null, List.of(), ORIGIN, java.util.Map.of()));
            assertFalse(first.isDone());
            assertEquals(1, fixture.scheduler.pendingTaskCount());

            SkillExecutionResult second = fixture.engine.invoke(
                            new SkillInvocation("second-run", "delayed", "MANUAL", null, List.of(), ORIGIN, java.util.Map.of()))
                    .get(5, SECONDS);
            assertEquals(Status.FAILED, second.status());
            assertTrue(second.message().contains("Pending delayed task limit exceeded (maximum 1)"));
            assertEquals(1, fixture.scheduler.pendingTaskCount());

            fixture.scheduler.advanceTicks(5);
            SkillExecutionResult firstResult = first.get(5, SECONDS);
            assertEquals(Status.SUCCESS, firstResult.status(), firstResult::message);
            assertEquals(2, firstResult.actionsExecuted());
            assertEquals(1, fixture.env.calls().size());
            assertEquals(0, fixture.scheduler.pendingTaskCount());

            CompletableFuture<SkillExecutionResult> third = fixture.engine.invoke(
                    new SkillInvocation("third-run", "delayed", "MANUAL", null, List.of(), ORIGIN, java.util.Map.of()));
            fixture.scheduler.advanceTicks(5);
            assertEquals(Status.SUCCESS, third.get(5, SECONDS).status());
        }
    }

    @Test
    void limitsApplyToDelayedAndChainedActions() throws Exception {
        SkillLimits limits = new SkillLimits(8, 3, 32, 128, 20L);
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
                          - type: DELAY
                            ticks: 5
                          - type: CHAIN
                            skill: second
                      second:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: MESSAGE
                            text: one
                          - type: MESSAGE
                            text: two
                    """);
            CompletableFuture<SkillExecutionResult> future = fixture.engine.invoke(
                    new SkillInvocation("first", player.id(), List.of(), ORIGIN));
            assertFalse(future.isDone());
            fixture.scheduler.advanceTicks(5);
            SkillExecutionResult result = future.get(5, SECONDS);
            assertEquals(Status.FAILED, result.status());
            assertTrue(result.message().contains("Action limit exceeded (maximum 3 actions per execution)"));
            assertEquals(3, result.actionsExecuted());
            assertEquals(1, result.chainDepth());
            assertEquals(List.of("message:alice:one"), fixture.env.calls());
        }
    }

    @Test
    void shutdownCancelsDelayedWorkAndRejectsNewWork() throws Exception {
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir)) {
            load(fixture, DELAYED_SKILL);
            CompletableFuture<SkillExecutionResult> future = fixture.engine.invoke(
                    new SkillInvocation("shutdown-run", "delayed", "MANUAL", null, List.of(), ORIGIN, java.util.Map.of()));
            assertFalse(future.isDone());
            fixture.engine.close();
            SkillExecutionResult result = future.get(5, SECONDS);
            assertEquals(Status.CANCELLED, result.status());
            assertEquals("NexusSkills is disabled", result.message());

            fixture.scheduler.advanceTicks(10);
            assertEquals(1, fixture.env.calls().size());
            assertFalse(fixture.env.calls().stream().anyMatch(call -> call.startsWith("particle:")));
            assertEquals(0, fixture.scheduler.pendingTaskCount());
            fixture.engine.close();

            ExecutionException invokeFailure = assertThrows(ExecutionException.class,
                    () -> fixture.engine.invoke(new SkillInvocation("delayed", null, List.of(), ORIGIN))
                            .get(2, SECONDS));
            assertTrue(invokeFailure.getCause() instanceof IllegalStateException);
            ExecutionException reloadFailure = assertThrows(ExecutionException.class,
                    () -> fixture.engine.reload().get(2, SECONDS));
            assertTrue(reloadFailure.getCause() instanceof IllegalStateException);
            assertTrue(fixture.engine.skills().isEmpty());
        }
    }

    @Test
    void failedReloadKeepsLastKnownGoodDefinitions() throws Exception {
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir)) {
            FakeTarget player = new FakeTarget("alice", true, true, ORIGIN);
            fixture.env.add(player);
            fixture.write("skills.yml", """
                    schema-version: 1
                    skills:
                      good:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: MESSAGE
                            text: v1
                    """);
            SkillLoadResult initial = fixture.reload();
            assertTrue(initial.success());
            assertEquals(1, initial.skillCount());
            assertEquals(Status.SUCCESS,
                    fixture.invoke(new SkillInvocation("good", player.id(), List.of(), ORIGIN)).status());

            fixture.write("skills.yml", """
                    schema-version: 1
                    skills:
                      good:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: UNKNOWN_ACTION
                      other:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: MESSAGE
                            text: other
                    """);
            SkillLoadResult failed = fixture.reload();
            assertFalse(failed.success());
            assertEquals(1, failed.skillCount());
            assertTrue(failed.errors().stream().anyMatch(error ->
                    error.contains("skills.yml") && error.contains("skill 'good'")
                            && error.contains("actions[0].type") && error.contains("UNKNOWN_ACTION")));
            assertEquals(1, fixture.engine.skills().size());
            assertEquals("good", fixture.engine.skills().getFirst().id());
            assertFalse(fixture.engine.actions().isRegistered("UNKNOWN_ACTION"));

            SkillExecutionResult stillGood = fixture.invoke(
                    new SkillInvocation("good", player.id(), List.of(), ORIGIN));
            assertEquals(Status.SUCCESS, stillGood.status());
            assertTrue(fixture.env.calls().contains("message:alice:v1"));

            fixture.write("skills.yml", """
                    schema-version: 1
                    skills:
                      good:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: MESSAGE
                            text: v2
                      extra:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: MESSAGE
                            text: extra
                    """);
            SkillLoadResult recovered = fixture.reload();
            assertTrue(recovered.success(), () -> "errors: " + recovered.errors());
            assertEquals(2, recovered.skillCount());
            assertEquals(2, fixture.engine.skills().size());
            fixture.env.clearCalls();
            SkillExecutionResult updated = fixture.invoke(
                    new SkillInvocation("good", player.id(), List.of(), ORIGIN));
            assertEquals(Status.SUCCESS, updated.status());
            assertEquals(List.of("message:alice:v2"), fixture.env.calls());
            assertEquals(Status.SUCCESS,
                    fixture.invoke(new SkillInvocation("extra", player.id(), List.of(), ORIGIN)).status());
        }
    }

    @Test
    void moduleLifecycleRegistersServiceLoadsAndCleansUp() throws Exception {
        Path skillsDir = tempDir.resolve("skills");
        Files.createDirectories(skillsDir);
        Files.writeString(skillsDir.resolve("skills.yml"), DELAYED_SKILL, StandardCharsets.UTF_8);
        TestNexusApi api = new TestNexusApi();
        FakeScheduler scheduler = new FakeScheduler();
        FakeEnvironment env = new FakeEnvironment();
        SkillEngine engine = new SkillEngine(SkillLimits.defaults(), scheduler, env, new Random(7L));
        Logger logger = Logger.getAnonymousLogger();
        logger.setLevel(Level.OFF);
        SkillsModule module = new SkillsModule(api, engine, skillsDir, logger);
        try {
            module.start();
            module.start();
            assertEquals(engine, api.registry().require(SkillsApi.SERVICE_KEY));
            SkillLoadResult reload = engine.reload().get(5, SECONDS);
            assertTrue(reload.success(), () -> "errors: " + reload.errors());
            assertEquals(1, reload.skillCount());
            assertNotNull(engine.skill("delayed").orElse(null));

            CompletableFuture<SkillExecutionResult> pending = engine.invoke(
                    new SkillInvocation("pending", "delayed", "MANUAL", null, List.of(), ORIGIN, java.util.Map.of()));
            assertFalse(pending.isDone());
            module.close();

            SkillExecutionResult cancelled = pending.get(5, SECONDS);
            assertEquals(Status.CANCELLED, cancelled.status());
            assertTrue(api.registry().find(SkillsApi.SERVICE_KEY).isEmpty());
            assertEquals(1, api.registry().closedRegistrations());

            scheduler.advanceTicks(10);
            assertTrue(env.calls().size() == 1);
            assertFalse(env.calls().stream().anyMatch(call -> call.startsWith("particle:")));
            assertEquals(0, scheduler.pendingTaskCount());

            module.close();
            assertEquals(1, api.registry().closedRegistrations());
            ExecutionException reloadFailure = assertThrows(ExecutionException.class,
                    () -> engine.reload().get(2, SECONDS));
            assertTrue(reloadFailure.getCause() instanceof IllegalStateException);
            ExecutionException invokeFailure = assertThrows(ExecutionException.class,
                    () -> engine.invoke(new SkillInvocation("delayed", null, List.of(), ORIGIN))
                            .get(2, SECONDS));
            assertTrue(invokeFailure.getCause() instanceof IllegalStateException);
        } finally {
            module.close();
            scheduler.close();
        }
    }

    @Test
    void moduleInitialLoadFailureAllowsRecoveryByReload() throws Exception {
        Path skillsDir = tempDir.resolve("skills");
        Files.createDirectories(skillsDir);
        Files.writeString(skillsDir.resolve("skills.yml"), """
                schema-version: 1
                skills:
                  broken:
                    trigger: MANUAL
                    target: SELF
                    actions:
                      - type: NOPE
                """, StandardCharsets.UTF_8);
        TestNexusApi api = new TestNexusApi();
        FakeScheduler scheduler = new FakeScheduler();
        FakeEnvironment env = new FakeEnvironment();
        SkillEngine engine = new SkillEngine(SkillLimits.defaults(), scheduler, env, new Random(7L));
        Logger logger = Logger.getAnonymousLogger();
        logger.setLevel(Level.OFF);
        SkillsModule module = new SkillsModule(api, engine, skillsDir, logger);
        try {
            module.start();
            SkillLoadResult initial = engine.reload().get(5, SECONDS);
            assertFalse(initial.success());
            assertEquals(0, initial.skillCount());
            assertTrue(engine.skills().isEmpty());
            assertNotNull(api.registry().require(SkillsApi.SERVICE_KEY));

            Files.writeString(skillsDir.resolve("skills.yml"), """
                    schema-version: 1
                    skills:
                      fixed:
                        trigger: MANUAL
                        target: SELF
                        actions:
                          - type: MESSAGE
                            text: fixed
                    """, StandardCharsets.UTF_8);
            SkillLoadResult recovered = engine.reload().get(5, SECONDS);
            assertTrue(recovered.success(), () -> "errors: " + recovered.errors());
            assertEquals(1, recovered.skillCount());
            assertEquals(1, engine.skills().size());
        } finally {
            module.close();
            scheduler.close();
        }
    }

    @Test
    void concurrentInvocationsAreSerializedAndComplete() throws Exception {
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
            int threads = 8;
            int perThread = 5;
            ExecutorService workers = Executors.newFixedThreadPool(threads);
            List<Future<List<SkillExecutionResult>>> submitted = new ArrayList<>();
            try {
                for (int worker = 0; worker < threads; worker++) {
                    submitted.add(workers.submit(() -> {
                        List<SkillExecutionResult> results = new ArrayList<>();
                        for (int index = 0; index < perThread; index++) {
                            try {
                                results.add(fixture.engine.invoke(
                                        new SkillInvocation("ping", null, List.of(), ORIGIN)).get(10, SECONDS));
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                                throw new RuntimeException(interrupted);
                            }
                        }
                        return results;
                    }));
                }
                List<SkillExecutionResult> all = new ArrayList<>();
                for (Future<List<SkillExecutionResult>> future : submitted) {
                    all.addAll(future.get(20, SECONDS));
                }
                assertEquals(threads * perThread, all.size());
                Set<String> executionIds = new HashSet<>();
                for (SkillExecutionResult result : all) {
                    assertEquals(Status.SUCCESS, result.status(), result::message);
                    assertEquals(1, result.actionsExecuted());
                    assertTrue(executionIds.add(result.executionId()));
                }
                assertEquals(threads * perThread, fixture.env.calls().size());
                assertTrue(fixture.env.calls().stream().allMatch(call -> call.startsWith("sound:entity.player.levelup")));
            } finally {
                workers.shutdownNow();
            }
        }
    }

    @Test
    void duplicateActiveExecutionIdIsRejected() throws Exception {
        try (SkillTestFixture fixture = SkillTestFixture.create(tempDir)) {
            load(fixture, DELAYED_SKILL);
            SkillInvocation first = new SkillInvocation(
                    "same-id", "delayed", "MANUAL", null, List.of(), ORIGIN, java.util.Map.of());
            CompletableFuture<SkillExecutionResult> firstFuture = fixture.engine.invoke(first);
            assertFalse(firstFuture.isDone());
            SkillInvocation duplicate = new SkillInvocation(
                    "same-id", "delayed", "MANUAL", null, List.of(), ORIGIN, java.util.Map.of());
            ExecutionException failure = assertThrows(ExecutionException.class,
                    () -> fixture.engine.invoke(duplicate).get(2, SECONDS));
            assertTrue(failure.getCause() instanceof IllegalStateException);
            assertTrue(failure.getCause().getMessage().contains("already active"));
            assertTrue(fixture.engine.cancelExecution("same-id"));
            assertEquals(Status.CANCELLED, firstFuture.get(5, SECONDS).status());
            assertEquals(0, fixture.scheduler.pendingTaskCount());
        }
    }
}
