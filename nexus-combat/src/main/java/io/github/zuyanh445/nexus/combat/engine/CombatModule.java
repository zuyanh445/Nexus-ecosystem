package io.github.zuyanh445.nexus.combat.engine;

import io.github.zuyanh445.nexus.api.NexusApi;
import io.github.zuyanh445.nexus.api.ServiceRegistration;
import io.github.zuyanh445.nexus.api.combat.CombatApi;
import io.github.zuyanh445.nexus.api.combat.ProfileReloadResult;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Module lifecycle owner: registers the combat service with NexusCore, starts
 * the engine and cleans up both on close. Independent of Paper for tests.
 */
public final class CombatModule implements AutoCloseable {

    private final NexusApi api;
    private final CombatEngine engine;
    private final Path profilesDirectory;
    private final Logger logger;
    private ServiceRegistration registration;

    public CombatModule(NexusApi api, CombatEngine engine, Path profilesDirectory, Logger logger) {
        this.api = Objects.requireNonNull(api, "api");
        this.engine = Objects.requireNonNull(engine, "engine");
        this.profilesDirectory = Objects.requireNonNull(profilesDirectory, "profilesDirectory");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /** Registers the service and starts asynchronous initial profile loading. Idempotent. */
    public synchronized void start() {
        if (registration != null) {
            return;
        }
        ServiceRegistration created = api.services().register(CombatApi.SERVICE_KEY, engine);
        try {
            CompletableFuture<ProfileReloadResult> initialLoad = engine.start(profilesDirectory);
            registration = created;
            initialLoad.whenComplete((result, error) -> reportInitialLoad(result, error));
        } catch (RuntimeException error) {
            created.close();
            throw error;
        }
    }

    private void reportInitialLoad(ProfileReloadResult result, Throwable error) {
        if (error != null) {
            logger.log(Level.WARNING, "NexusCombat initial profile load failed", unwrap(error));
            return;
        }
        if (result.success()) {
            logger.info("NexusCombat loaded " + result.profileCount() + " combat profile(s)");
        } else {
            logger.warning("NexusCombat initial profile load rejected: "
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
