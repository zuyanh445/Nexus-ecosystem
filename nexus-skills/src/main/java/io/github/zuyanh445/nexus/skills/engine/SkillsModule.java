package io.github.zuyanh445.nexus.skills.engine;

import io.github.zuyanh445.nexus.api.NexusApi;
import io.github.zuyanh445.nexus.api.ServiceRegistration;
import io.github.zuyanh445.nexus.api.skills.SkillLoadResult;
import io.github.zuyanh445.nexus.api.skills.SkillsApi;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Module lifecycle owner: registers the skills service with NexusCore, starts
 * the engine and cleans up both on close. Independent of Paper for tests.
 */
public final class SkillsModule implements AutoCloseable {

    private final NexusApi api;
    private final SkillEngine engine;
    private final Path skillsDirectory;
    private final Logger logger;
    private ServiceRegistration registration;

    public SkillsModule(NexusApi api, SkillEngine engine, Path skillsDirectory, Logger logger) {
        this.api = Objects.requireNonNull(api, "api");
        this.engine = Objects.requireNonNull(engine, "engine");
        this.skillsDirectory = Objects.requireNonNull(skillsDirectory, "skillsDirectory");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /** Registers the service and starts asynchronous initial loading. Idempotent. */
    public synchronized void start() {
        if (registration != null) {
            return;
        }
        ServiceRegistration created = api.services().register(SkillsApi.SERVICE_KEY, engine);
        try {
            CompletableFuture<SkillLoadResult> initialLoad = engine.start(skillsDirectory);
            registration = created;
            initialLoad.whenComplete((result, error) -> reportInitialLoad(result, error));
        } catch (RuntimeException error) {
            created.close();
            throw error;
        }
    }

    private void reportInitialLoad(SkillLoadResult result, Throwable error) {
        if (error != null) {
            logger.log(Level.WARNING, "NexusSkills initial skill load failed", unwrap(error));
            return;
        }
        if (result.success()) {
            logger.info("NexusSkills loaded " + result.skillCount() + " skill definition(s)");
        } else {
            logger.warning("NexusSkills initial skill load rejected: " + String.join("; ", result.errors()));
        }
    }

    private static Throwable unwrap(Throwable error) {
        Throwable current = error;
        while ((current instanceof CompletionException || current instanceof ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    /** Unregisters the service and closes the engine. Idempotent. */
    @Override
    public synchronized void close() {
        if (registration != null) {
            try {
                registration.close();
            } finally {
                registration = null;
            }
        }
        engine.close();
    }
}
