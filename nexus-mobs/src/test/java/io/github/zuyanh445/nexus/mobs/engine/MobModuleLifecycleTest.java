package io.github.zuyanh445.nexus.mobs.engine;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import io.github.zuyanh445.nexus.api.mobs.MobReloadResult;
import io.github.zuyanh445.nexus.api.mobs.MobsApi;
import io.github.zuyanh445.nexus.mobs.support.TestNexusApi;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MobModuleLifecycleTest {

    @TempDir
    Path tempDir;

    private static Logger silentLogger() {
        Logger logger = Logger.getAnonymousLogger();
        logger.setLevel(Level.OFF);
        return logger;
    }

    @Test
    void startRegistersServiceLoadsDefinitionsAndCloseRemovesIt() throws Exception {
        Path mobs = tempDir.resolve("mobs");
        Files.createDirectories(mobs);
        Files.writeString(mobs.resolve("alpha.yml"), """
                schema-version: 1
                id: example:alpha
                entity-type: minecraft:zombie
                """);
        TestNexusApi api = new TestNexusApi();
        MobEngine engine = new MobEngine(MobLimits.defaults());
        MobModule module = new MobModule(api, engine, mobs, silentLogger());

        module.start();
        module.start();
        assertSame(engine, api.registry().require(MobsApi.SERVICE_KEY));
        MobReloadResult reload = engine.reload().get(5, SECONDS);
        assertTrue(reload.success(), () -> "errors: " + reload.errors());
        assertEquals(1, reload.definitionCount());
        assertTrue(engine.definition("example:alpha").isPresent());

        module.close();
        module.close();
        assertTrue(api.registry().find(MobsApi.SERVICE_KEY).isEmpty());
        assertEquals(1, api.registry().closedRegistrations());
        assertTrue(engine.definitions().isEmpty());
        assertThrows(java.util.concurrent.ExecutionException.class,
                () -> engine.reload().get(1, SECONDS));
    }

    @Test
    void closeWithoutStartClosesEngineAndIsIdempotent() {
        TestNexusApi api = new TestNexusApi();
        MobEngine engine = new MobEngine(MobLimits.defaults());
        MobModule module = new MobModule(api, engine, tempDir.resolve("mobs"), silentLogger());
        module.close();
        module.close();
        assertEquals(0, api.registry().closedRegistrations());
        assertTrue(api.registry().find(MobsApi.SERVICE_KEY).isEmpty());
        assertTrue(engine.definitions().isEmpty());
    }

    @Test
    void duplicateServiceRegistrationFailsStartWithoutLeakingRegistration() {
        TestNexusApi api = new TestNexusApi();
        MobEngine engine = new MobEngine(MobLimits.defaults());
        api.registry().register(MobsApi.SERVICE_KEY, new MobsApi() {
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
                return CompletableFuture.completedFuture(
                        new MobReloadResult(true, 0, List.of()));
            }
        });
        MobModule module = new MobModule(api, engine, tempDir.resolve("mobs"), silentLogger());
        assertThrows(IllegalStateException.class, module::start);
        assertEquals(0, api.registry().closedRegistrations());
        module.close();
        // The pre-existing service belongs to the test, not to the failed module registration.
        assertTrue(api.registry().find(MobsApi.SERVICE_KEY).isPresent());
    }
}
