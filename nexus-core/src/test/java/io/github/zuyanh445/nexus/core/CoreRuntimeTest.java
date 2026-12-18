package io.github.zuyanh445.nexus.core;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import io.github.zuyanh445.nexus.api.NexusApi;
import io.github.zuyanh445.nexus.api.NexusEvent;
import io.github.zuyanh445.nexus.api.ServiceKey;
import io.github.zuyanh445.nexus.api.ServiceRegistration;
import io.github.zuyanh445.nexus.paper.IntegrationState;
import io.github.zuyanh445.nexus.paper.PaperPlatformInfo;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CoreRuntimeTest {

    private static final String VALID_CONFIG = """
            storage:
              type: sqlite
              sqlite:
                file: data/nexus.db
            diagnostics:
              debug: false
            """;
    private static final PaperPlatformInfo PLATFORM =
            new PaperPlatformInfo("Paper", "git-Paper-277", "26.3");

    private record TestEvent() implements NexusEvent {
    }

    @TempDir
    Path tempDir;

    @Test
    void startsAsynchronouslyReportsStatusAndCleansUp() throws Exception {
        CoreRuntime runtime = runtime(VALID_CONFIG);
        assertTrue(runtime.statusLines().contains("Storage: initializing"));
        assertTrue(runtime.statusLines().contains("Modules: loading"));

        runtime.start();
        waitFor(runtime, "Storage: sqlite ready (schema v1)");
        waitFor(runtime, "Modules: nexus-core 0.1.0-SNAPSHOT; metadata valid");

        assertTrue(Files.exists(tempDir.resolve("config.yml")));
        assertTrue(Files.exists(tempDir.resolve("data/nexus.db")));
        List<String> lines = runtime.statusLines();
        assertEquals("NexusCore 0.1.0-SNAPSHOT (Nexus API 0.1.0)", lines.getFirst());
        assertTrue(lines.stream().anyMatch(line -> line.contains("MythicMobs: absent")));

        NexusApi api = runtime.api();
        assertEquals("0.1.0", NexusApi.API_VERSION);
        assertEquals("0.1.0-SNAPSHOT", api.coreVersion());
        ServiceKey<String> key = ServiceKey.of("test", "value", String.class);
        ServiceRegistration registration = api.services().register(key, "ok");
        assertEquals("ok", api.services().require(key));
        registration.close();
        assertTrue(api.services().find(key).isEmpty());

        runtime.stop();
        runtime.stop();
        assertTrue(runtime.statusLines().contains("Storage: shut down"));
        assertThrows(IllegalStateException.class, () -> api.services().register(key, "after"));
        assertThrows(IllegalStateException.class, () -> api.events().publish(new TestEvent()));
    }

    @Test
    void invalidConfigLeavesStorageDisabled() throws Exception {
        CoreRuntime runtime = runtime(VALID_CONFIG.replace("type: sqlite", "type: mysql"));
        runtime.start();
        waitFor(runtime, "Storage: unavailable (config:");
        assertFalse(Files.exists(tempDir.resolve("data/nexus.db")));
        runtime.stop();
        assertTrue(runtime.statusLines().contains("Storage: shut down"));
    }

    private CoreRuntime runtime(String config) {
        Logger logger = Logger.getAnonymousLogger();
        logger.setLevel(Level.OFF);
        Map<String, IntegrationState> integrations = new LinkedHashMap<>();
        integrations.put("MythicMobs", IntegrationState.ABSENT);
        integrations.put("MMOItems", IntegrationState.ABSENT);
        return new CoreRuntime(
                logger,
                tempDir,
                () -> new ByteArrayInputStream(config.getBytes(UTF_8)),
                CoreRuntimeTest.class,
                PLATFORM,
                integrations,
                "0.1.0-SNAPSHOT");
    }

    private static void waitFor(CoreRuntime runtime, String fragment) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (runtime.statusLines().stream().anyMatch(line -> line.contains(fragment))) {
                return;
            }
            Thread.sleep(25);
        }
        fail("Timed out waiting for status fragment '" + fragment + "'; last status: " + runtime.statusLines());
    }
}
