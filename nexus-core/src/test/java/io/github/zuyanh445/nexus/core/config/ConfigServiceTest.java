package io.github.zuyanh445.nexus.core.config;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.core.async.BoundedSerialExecutor;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigServiceTest {

    private static final String VALID = """
            storage:
              type: sqlite
              sqlite:
                file: data/nexus.db
            diagnostics:
              debug: false
            """;

    @TempDir
    Path tempDir;

    private BoundedSerialExecutor executor;

    @AfterEach
    void tearDown() {
        if (executor != null) {
            executor.close(Duration.ofSeconds(2));
        }
    }

    @Test
    void initialLoadCreatesDefaultFileAndPublishesSnapshot() throws Exception {
        ConfigService service = service(VALID);
        CoreConfig config = service.loadInitial().get(5, TimeUnit.SECONDS);
        assertEquals("data/nexus.db", config.sqliteFile());
        assertFalse(config.diagnostics().debug());
        assertEquals(Optional.of(config), service.current());
        Path file = tempDir.resolve("config.yml");
        assertTrue(Files.exists(file));
        assertEquals(VALID, Files.readString(file));
    }

    @Test
    void reloadPublishesValidatedCandidate() throws Exception {
        ConfigService service = service(VALID);
        CoreConfig initial = service.loadInitial().get(5, TimeUnit.SECONDS);
        String updated = VALID
                .replace("data/nexus.db", "data/other.db")
                .replace("debug: false", "debug: true");
        Files.writeString(tempDir.resolve("config.yml"), updated);

        CoreConfig reloaded = service.reload().get(5, TimeUnit.SECONDS);
        assertTrue(reloaded.diagnostics().debug());
        assertEquals("data/other.db", reloaded.sqliteFile());
        assertEquals(reloaded, service.current().orElseThrow());
        assertFalse(initial.equals(reloaded));
    }

    @Test
    void failedReloadKeepsLastKnownGoodSnapshot() throws Exception {
        ConfigService service = service(VALID);
        CoreConfig initial = service.loadInitial().get(5, TimeUnit.SECONDS);
        String invalid = VALID.replace("type: sqlite", "type: mysql");
        Files.writeString(tempDir.resolve("config.yml"), invalid);

        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> service.reload().get(5, TimeUnit.SECONDS));
        assertInstanceOf(ConfigValidationException.class, failure.getCause());
        assertEquals(initial, service.current().orElseThrow());
        assertEquals(invalid, Files.readString(tempDir.resolve("config.yml")));

        Files.writeString(tempDir.resolve("config.yml"), VALID.replace("debug: false", "debug: true"));
        CoreConfig recovered = service.reload().get(5, TimeUnit.SECONDS);
        assertTrue(recovered.diagnostics().debug());
        assertEquals(recovered, service.current().orElseThrow());
    }

    @Test
    void missingDefaultResourceFailsWithoutPublishing() {
        executor = new BoundedSerialExecutor("test-config-io");
        ConfigService service = new ConfigService(executor, tempDir, () -> null);
        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> service.loadInitial().get(5, TimeUnit.SECONDS));
        assertInstanceOf(ConfigService.ConfigIoException.class, failure.getCause());
        assertTrue(service.current().isEmpty());
        assertFalse(Files.exists(tempDir.resolve("config.yml")));
    }

    @Test
    void oversizedConfigFileIsRejected() throws Exception {
        Files.writeString(tempDir.resolve("config.yml"), "x".repeat(ConfigService.MAX_CONFIG_BYTES + 1));
        ConfigService service = service(VALID);
        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> service.loadInitial().get(5, TimeUnit.SECONDS));
        assertInstanceOf(ConfigService.ConfigIoException.class, failure.getCause());
        assertTrue(service.current().isEmpty());
    }

    @Test
    void invalidDefaultConfigIsRejectedWithoutPublishing() {
        ConfigService service = service(VALID.replace("type: sqlite", "type: mysql"));
        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> service.loadInitial().get(5, TimeUnit.SECONDS));
        assertInstanceOf(ConfigValidationException.class, failure.getCause());
        assertTrue(service.current().isEmpty());
        assertTrue(Files.exists(tempDir.resolve("config.yml")));
    }

    @Test
    void closedServiceRejectsNewLoads() throws Exception {
        ConfigService service = service(VALID);
        service.loadInitial().get(5, TimeUnit.SECONDS);
        service.close();
        CompletableFuture<CoreConfig> future = service.reload();
        assertTrue(future.isCompletedExceptionally());
        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> future.get(1, TimeUnit.SECONDS));
        assertInstanceOf(RejectedExecutionException.class, failure.getCause());
    }

    private ConfigService service(String defaultContent) {
        executor = new BoundedSerialExecutor("test-config-io");
        return new ConfigService(executor, tempDir,
                () -> new ByteArrayInputStream(defaultContent.getBytes(UTF_8)));
    }
}
