package io.github.zuyanh445.nexus.skills.support;

import io.github.zuyanh445.nexus.api.skills.SkillExecutionResult;
import io.github.zuyanh445.nexus.api.skills.SkillInvocation;
import io.github.zuyanh445.nexus.api.skills.SkillLimits;
import io.github.zuyanh445.nexus.api.skills.SkillLoadResult;
import io.github.zuyanh445.nexus.skills.engine.SkillEngine;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.random.RandomGenerator;

/** Test fixture with a started engine, fake scheduler/environment and temp skills directory. */
public final class SkillTestFixture implements AutoCloseable {

    public final Path skillsDir;
    public final FakeScheduler scheduler;
    public final FakeEnvironment env;
    public final SkillEngine engine;

    private SkillTestFixture(
            Path skillsDir, FakeScheduler scheduler, FakeEnvironment env, SkillEngine engine) {
        this.skillsDir = skillsDir;
        this.scheduler = scheduler;
        this.env = env;
        this.engine = engine;
    }

    public static SkillTestFixture create(
            Path tempDir, SkillLimits limits, RandomGenerator random) throws Exception {
        Path skillsDir = tempDir.resolve("skills");
        Files.createDirectories(skillsDir);
        FakeScheduler scheduler = new FakeScheduler();
        FakeEnvironment env = new FakeEnvironment();
        SkillEngine engine = new SkillEngine(limits, scheduler, env, random);
        try {
            engine.start(skillsDir).get(5, TimeUnit.SECONDS);
        } catch (Exception error) {
            engine.close();
            scheduler.close();
            throw error;
        }
        return new SkillTestFixture(skillsDir, scheduler, env, engine);
    }

    public static SkillTestFixture create(Path tempDir) throws Exception {
        return create(tempDir, SkillLimits.defaults(), new java.util.Random(42L));
    }

    public void write(String fileName, String yaml) throws IOException {
        Files.writeString(skillsDir.resolve(fileName), yaml, StandardCharsets.UTF_8);
    }

    public SkillLoadResult reload() throws Exception {
        return engine.reload().get(5, TimeUnit.SECONDS);
    }

    public SkillExecutionResult invoke(SkillInvocation invocation) throws Exception {
        return engine.invoke(invocation).get(5, TimeUnit.SECONDS);
    }

    @Override
    public void close() {
        engine.close();
        scheduler.close();
    }
}
