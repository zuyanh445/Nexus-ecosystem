package io.github.zuyanh445.nexus.mobs.engine;

import io.github.zuyanh445.nexus.api.NexusApi;
import io.github.zuyanh445.nexus.api.ServiceRegistration;
import io.github.zuyanh445.nexus.api.mobs.MobReloadResult;
import io.github.zuyanh445.nexus.api.mobs.MobsApi;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Module lifecycle owner: registers the mobs service with NexusCore, starts
 * the engine and cleans up both on close. Independent of Paper for tests.
 */
public final class MobModule implements AutoCloseable {

    private final NexusApi api;
    private final MobEngine engine;
    private final Path mobsDirectory;
    private final Logger logger;
    private ServiceRegistration registration;

    public MobModule(NexusApi api, MobEngine engine, Path mobsDirectory, Logger logger) {
        this.api = Objects.requireNonNull(api, "api");
        this.engine = Objects.requireNonNull(engine, "engine");
        this.mobsDirectory = Objects.requireNonNull(mobsDirectory, "mobsDirectory");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /** Registers the service and starts asynchronous initial loading. Idempotent. */
    public synchronized void start() {
        if (registration != null) {
            return;
        }
        ServiceRegistration created = api.services().register(MobsApi.SERVICE_KEY, engine);
        try {
            CompletableFuture<MobReloadResult> initialLoad = engine.start(mobsDirectory);
            registration = created;
            initialLoad.whenComplete((result, error) -> reportInitialLoad(result, error));
        } catch (RuntimeException error) {
            created.close();
            throw error;
        }
    }

    private void reportInitialLoad(MobReloadResult result, Throwable error) {
        if (error != null) {
            logger.log(Level.WARNING, "NexusMobs initial mob definition load failed", unwrap(error));
            return;
        }
        if (result.success()) {
            logger.info("NexusMobs loaded " + result.definitionCount() + " mob definition(s)");
        } else {
            logger.warning("NexusMobs initial mob definition load rejected: "
                    + String.join("; ", result.errors()));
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
