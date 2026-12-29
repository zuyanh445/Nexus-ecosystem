package io.github.zuyanh445.nexus.mobs.engine;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import io.github.zuyanh445.nexus.api.mobs.MobReloadResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MobEngineReloadTest {

    @TempDir
    Path tempDir;

    private static String mobYaml(String id, String entityType, String displayName) {
        return """
                schema-version: 1
                id: %s
                entity-type: %s
                display-name: %s
                """.formatted(id, entityType, displayName);
    }

    private static void write(Path dir, String fileName, String yaml) throws IOException {
        Path file = dir.resolve(fileName);
        Files.createDirectories(file.getParent());
        Files.writeString(file, yaml);
    }

    private static MobReloadResult get(java.util.concurrent.CompletableFuture<MobReloadResult> future)
            throws Exception {
        return future.get(5, SECONDS);
    }

    @Test
    void startLoadsInitialDefinitionsAndReloadReplacesCatalogAtomically() throws Exception {
        Path dir = tempDir.resolve("mobs");
        write(dir, "beta.yml", mobYaml("example:beta", "minecraft:husk", "Beta"));
        write(dir, "alpha.yml", mobYaml("example:alpha", "minecraft:zombie", "Alpha"));
        try (MobEngine engine = new MobEngine(MobLimits.defaults())) {
            MobReloadResult initial = get(engine.start(dir));
            assertTrue(initial.success(), () -> "errors: " + initial.errors());
            assertEquals(2, initial.definitionCount());
            assertEquals(List.of("example:alpha", "example:beta"),
                    engine.definitions().stream().map(MobDefinition::id).toList());
            assertEquals(Optional.of("Alpha"), engine.definition("example:alpha")
                    .map(MobDefinition::displayName));
            assertEquals(Optional.empty(), engine.definition(null));
            assertEquals(Optional.empty(), engine.definition("example:missing"));
            assertThrows(UnsupportedOperationException.class,
                    () -> engine.definitions().clear());

            Files.delete(dir.resolve("beta.yml"));
            write(dir, "alpha.yml", mobYaml("example:alpha", "minecraft:zombie", "Alpha Two"));
            write(dir, "gamma.yml", mobYaml("example:gamma", "minecraft:breeze", "Gamma"));
            MobReloadResult reload = get(engine.reload());
            assertTrue(reload.success(), () -> "errors: " + reload.errors());
            assertEquals(2, reload.definitionCount());
            assertEquals(List.of("example:alpha", "example:gamma"),
                    engine.definitions().stream().map(MobDefinition::id).toList());
            assertEquals(Optional.of("Alpha Two"), engine.definition("example:alpha")
                    .map(MobDefinition::displayName));
            assertEquals(Optional.empty(), engine.definition("example:beta"));
        }
    }

    @Test
    void failedReloadPreservesLastKnownGoodCatalogAndReportsErrors() throws Exception {
        Path dir = tempDir.resolve("mobs");
        write(dir, "alpha.yml", mobYaml("example:alpha", "minecraft:zombie", "Alpha"));
        write(dir, "beta.yml", mobYaml("example:beta", "minecraft:husk", "Beta"));
        try (MobEngine engine = new MobEngine(MobLimits.defaults())) {
            assertTrue(get(engine.start(dir)).success());
            List<MobDefinition> before = engine.definitions();

            write(dir, "broken.yml", """
                    schema-version: 1
                    id: example:broken
                    entity-type: minecraft:zombie
                    attributes:
                      minecraft:armor: 31.0
                    """);
            MobReloadResult failed = get(engine.reload());
            assertFalse(failed.success());
            assertEquals(2, failed.definitionCount());
            assertFalse(failed.errors().isEmpty());
            String joined = String.join("\n", failed.errors());
            assertTrue(joined.contains("broken.yml"), joined);
            assertTrue(joined.contains("mob 'example:broken'"), joined);
            assertTrue(joined.contains("attributes.minecraft:armor"), joined);
            assertEquals(before, engine.definitions());
            assertEquals(Optional.of(before.get(0)), engine.definition("example:alpha"));

            Files.delete(dir.resolve("broken.yml"));
            write(dir, "gamma.yml", mobYaml("example:gamma", "minecraft:skeleton", "Gamma"));
            MobReloadResult recovered = get(engine.reload());
            assertTrue(recovered.success(), () -> "errors: " + recovered.errors());
            assertEquals(3, recovered.definitionCount());
            assertTrue(engine.definition("example:gamma").isPresent());
        }
    }

    @Test
    void duplicateIdsRejectWholeReloadAndPreserveCatalog() throws Exception {
        Path dir = tempDir.resolve("mobs");
        write(dir, "one.yml", mobYaml("example:same", "minecraft:zombie", "One"));
        try (MobEngine engine = new MobEngine(MobLimits.defaults())) {
            assertTrue(get(engine.start(dir)).success());
            List<MobDefinition> before = engine.definitions();
            write(dir, "two.yml", mobYaml("example:same", "minecraft:husk", "Two"));
            MobReloadResult failed = get(engine.reload());
            assertFalse(failed.success());
            assertEquals(1, failed.definitionCount());
            String joined = String.join("\n", failed.errors());
            assertTrue(joined.contains("two.yml: mob 'example:same': id: duplicate mob ID "
                    + "'example:same' (already defined in one.yml)"), joined);
            assertEquals(before, engine.definitions());
        }
    }

    @Test
    void failedInitialLoadLeavesEmptyCatalogAndAllowsRecovery() throws Exception {
        Path dir = tempDir.resolve("mobs");
        write(dir, "broken.yml", """
                schema-version: 1
                id: example:broken
                entity-type: minecraft:not_a_mob
                """);
        try (MobEngine engine = new MobEngine(MobLimits.defaults())) {
            MobReloadResult initial = get(engine.start(dir));
            assertFalse(initial.success());
            assertEquals(0, initial.definitionCount());
            assertFalse(initial.errors().isEmpty());
            assertTrue(engine.definitions().isEmpty());

            write(dir, "broken.yml", mobYaml("example:fixed", "minecraft:zombie", "Fixed"));
            MobReloadResult recovered = get(engine.reload());
            assertTrue(recovered.success(), () -> "errors: " + recovered.errors());
            assertEquals(1, recovered.definitionCount());
            assertTrue(engine.definition("example:fixed").isPresent());
        }
    }

    @Test
    void reloadBeforeStartAndAfterCloseFailAsynchronously() throws Exception {
        Path dir = tempDir.resolve("mobs");
        MobEngine engine = new MobEngine(MobLimits.defaults());
        ExecutionException notStarted = assertThrows(ExecutionException.class,
                () -> get(engine.reload()));
        assertTrue(notStarted.getCause() instanceof IllegalStateException);
        assertTrue(notStarted.getCause().getMessage().contains("has not started"));

        MobReloadResult initial = get(engine.start(dir));
        assertTrue(initial.success());
        assertThrows(IllegalStateException.class, () -> engine.start(dir));

        engine.close();
        engine.close();
        ExecutionException disabled = assertThrows(ExecutionException.class,
                () -> get(engine.reload()));
        assertTrue(disabled.getCause() instanceof IllegalStateException);
        assertTrue(disabled.getCause().getMessage().contains("disabled"));
        assertThrows(IllegalStateException.class, () -> engine.start(dir));
        assertTrue(engine.definitions().isEmpty());
    }

    @Test
    void mobLimitsValidateAndExposeDefaults() {
        MobLimits defaults = MobLimits.defaults();
        assertEquals(64, defaults.maxMobFiles());
        assertEquals(64, defaults.maxDefinitions());
        assertEquals(64 * 1024, defaults.maxMobFileBytes());
        assertEquals(64 * 1024, defaults.maxMobCodePoints());
        assertEquals(20, defaults.maxMobAliases());
        assertEquals(16, defaults.maxQueuedReloadTasks());
        assertThrows(IllegalArgumentException.class,
                () -> new MobLimits(0, 64, 65536, 65536, 20, 16));
        assertThrows(IllegalArgumentException.class,
                () -> new MobLimits(64, 0, 65536, 65536, 20, 16));
        assertThrows(IllegalArgumentException.class,
                () -> new MobLimits(64, 64, 0, 65536, 20, 16));
        assertThrows(IllegalArgumentException.class,
                () -> new MobLimits(64, 64, 65536, 0, 20, 16));
        assertThrows(IllegalArgumentException.class,
                () -> new MobLimits(64, 64, 65536, 65536, -1, 16));
        assertThrows(IllegalArgumentException.class,
                () -> new MobLimits(64, 64, 65536, 65536, 20, 0));
        new MobLimits(1, 1, 1, 1, 0, 1);
    }
}
