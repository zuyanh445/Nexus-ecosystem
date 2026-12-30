package io.github.zuyanh445.nexus.mobs.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.mobs.BossConfig;
import io.github.zuyanh445.nexus.api.mobs.DropEntry;
import io.github.zuyanh445.nexus.api.mobs.DropTable;
import io.github.zuyanh445.nexus.api.mobs.MobAttribute;
import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import io.github.zuyanh445.nexus.api.mobs.MobEquipmentSlot;
import io.github.zuyanh445.nexus.mobs.engine.MobLimits;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MobDefinitionLoaderTest {

    private static final String VALID_FULL = """
            schema-version: 1
            id: example:bone_guard
            entity-type: minecraft:skeleton
            display-name: Bone Guard
            attributes:
              minecraft:max_health: 40.0
              minecraft:attack_damage: 6.0
              minecraft:movement_speed: 0.25
              minecraft:armor: 5.0
            equipment:
              main-hand: minecraft:iron_sword
              head: minecraft:iron_helmet
            drops:
              - id: example:bone
                item: minecraft:bone
                weight: 10.0
                min-quantity: 1
                max-quantity: 3
              - id: example:arrow
                item: minecraft:arrow
                weight: 2.5
                min-quantity: 1
                max-quantity: 1
            boss:
              transition-threshold: 0.5
              transition-cooldown-ticks: 20
            """;

    private static final String MINIMAL = """
            schema-version: 1
            id: example:minimal
            entity-type: minecraft:zombie
            """;

    @TempDir
    Path tempDir;

    private static MobLimits limits(
            int maxMobFiles,
            int maxDefinitions,
            int maxMobFileBytes,
            int maxMobCodePoints,
            int maxMobAliases) {
        return new MobLimits(
                maxMobFiles, maxDefinitions, maxMobFileBytes, maxMobCodePoints,
                maxMobAliases, 16);
    }

    private static void write(Path dir, String fileName, String yaml) throws IOException {
        Path file = dir.resolve(fileName);
        Files.createDirectories(file.getParent());
        Files.writeString(file, yaml);
    }

    private static Path caseDir(Path base, int index) {
        return base.resolve("case-" + index);
    }

    private static void assertRejected(Path dir, String yaml, String... fragments)
            throws IOException {
        write(dir, "mob.yml", yaml);
        MobLoadOutcome outcome = new MobDefinitionLoader(MobLimits.defaults()).loadDirectory(dir);
        assertFalse(outcome.success(), "expected rejection but got: " + outcome.definitions());
        assertNull(outcome.definitions());
        assertFalse(outcome.errors().isEmpty());
        String joined = String.join("\n", outcome.errors());
        for (String fragment : fragments) {
            assertTrue(joined.contains(fragment),
                    () -> "expected '" + fragment + "' in errors:\n" + joined);
        }
    }

    private static String cropEntry(int index) {
        return """
                  - id: example:entry_%d
                    item: minecraft:bone
                    weight: 1.0
                    min-quantity: 1
                    max-quantity: 1
                """.formatted(index);
    }

    @Test
    void loadsFullDefinitionAndPreservesAllFields() throws IOException {
        Path dir = tempDir.resolve("mobs");
        write(dir, "bone_guard.yml", VALID_FULL);
        MobLoadOutcome outcome = new MobDefinitionLoader(MobLimits.defaults()).loadDirectory(dir);
        assertTrue(outcome.success(), () -> "errors: " + outcome.errors());
        assertEquals(1, outcome.definitions().size());
        MobDefinition definition = outcome.definitions().get("example:bone_guard");
        assertEquals(1, definition.schemaVersion());
        assertEquals("example:bone_guard", definition.id());
        assertEquals("minecraft:skeleton", definition.entityType());
        assertEquals("Bone Guard", definition.displayName());
        assertEquals(40.0, definition.attributes().get(MobAttribute.MAX_HEALTH));
        assertEquals(6.0, definition.attributes().get(MobAttribute.ATTACK_DAMAGE));
        assertEquals(0.25, definition.attributes().get(MobAttribute.MOVEMENT_SPEED));
        assertEquals(5.0, definition.attributes().get(MobAttribute.ARMOR));
        assertEquals(4, definition.attributes().size());
        assertEquals("minecraft:iron_sword",
                definition.equipment().get(MobEquipmentSlot.MAIN_HAND));
        assertEquals("minecraft:iron_helmet",
                definition.equipment().get(MobEquipmentSlot.HEAD));
        assertEquals(2, definition.equipment().size());
        DropTable drops = definition.drops();
        assertEquals(List.of("example:arrow", "example:bone"),
                drops.entries().stream().map(DropEntry::id).toList());
        assertEquals("minecraft:arrow", drops.entries().get(0).itemId());
        assertEquals(2.5, drops.entries().get(0).weight());
        assertEquals(1, drops.entries().get(0).minQuantity());
        assertEquals(1, drops.entries().get(0).maxQuantity());
        assertEquals("minecraft:bone", drops.entries().get(1).itemId());
        assertEquals(10.0, drops.entries().get(1).weight());
        assertEquals(1, drops.entries().get(1).minQuantity());
        assertEquals(3, drops.entries().get(1).maxQuantity());
        assertEquals(12.5, drops.totalWeight());
        assertEquals(new BossConfig(0.5, 20), definition.boss());
    }

    @Test
    void loadsMinimalDefinitionAndDefaultsWithEmptyDirectory() throws IOException {
        Path dir = tempDir.resolve("minimal");
        write(dir, "minimal.yml", MINIMAL);
        MobLoadOutcome outcome = new MobDefinitionLoader(MobLimits.defaults()).loadDirectory(dir);
        assertTrue(outcome.success(), () -> "errors: " + outcome.errors());
        MobDefinition definition = outcome.definitions().get("example:minimal");
        assertNull(definition.displayName());
        assertNull(definition.boss());
        assertTrue(definition.attributes().isEmpty());
        assertTrue(definition.equipment().isEmpty());
        assertTrue(definition.drops().isEmpty());
        assertEquals(DropTable.EMPTY, definition.drops());

        Path empty = tempDir.resolve("empty-mobs");
        MobLoadOutcome emptyOutcome =
                new MobDefinitionLoader(MobLimits.defaults()).loadDirectory(empty);
        assertTrue(emptyOutcome.success(), () -> "errors: " + emptyOutcome.errors());
        assertTrue(emptyOutcome.definitions().isEmpty());
        assertTrue(Files.isDirectory(empty));
    }

    @Test
    void loadsMultipleFilesSortedByIdAndRejectsDuplicateIds() throws IOException {
        Path dir = tempDir.resolve("multi");
        write(dir, "b.yml", "schema-version: 1\nid: example:beta\nentity-type: minecraft:husk\n");
        write(dir, "a.yml", "schema-version: 1\nid: example:alpha\nentity-type: minecraft:zombie\n");
        MobLoadOutcome outcome = new MobDefinitionLoader(MobLimits.defaults()).loadDirectory(dir);
        assertTrue(outcome.success(), () -> "errors: " + outcome.errors());
        assertEquals(List.of("example:alpha", "example:beta"),
                new ArrayList<>(outcome.definitions().keySet()));

        Path duplicate = tempDir.resolve("duplicate");
        write(duplicate, "one.yml",
                "schema-version: 1\nid: example:same\nentity-type: minecraft:zombie\n");
        write(duplicate, "two.yml",
                "schema-version: 1\nid: example:same\nentity-type: minecraft:husk\n");
        MobLoadOutcome duplicateOutcome =
                new MobDefinitionLoader(MobLimits.defaults()).loadDirectory(duplicate);
        assertFalse(duplicateOutcome.success());
        assertNull(duplicateOutcome.definitions());
        String joined = String.join("\n", duplicateOutcome.errors());
        assertTrue(joined.contains("two.yml: mob 'example:same': id: duplicate mob ID "
                + "'example:same' (already defined in one.yml)"), joined);
    }

    @Test
    void rejectsMissingAndInvalidSchemaIdAndEntityType() throws IOException {
        assertRejected(caseDir(tempDir, 0), """
                id: example:test
                entity-type: minecraft:zombie
                """, "schema-version", "required field is missing");
        assertRejected(caseDir(tempDir, 1), """
                schema-version: 2
                id: example:test
                entity-type: minecraft:zombie
                """, "schema-version", "unsupported schema-version 2");
        assertRejected(caseDir(tempDir, 2), """
                schema-version: '1'
                id: example:test
                entity-type: minecraft:zombie
                """, "schema-version", "must be an integer");
        assertRejected(caseDir(tempDir, 3), """
                schema-version: 1
                entity-type: minecraft:zombie
                """, "id", "required field is missing");
        assertRejected(caseDir(tempDir, 4), """
                schema-version: 1
                id: 123
                entity-type: minecraft:zombie
                """, "id", "must be a string");
        assertRejected(caseDir(tempDir, 5), """
                schema-version: 1
                id: Bad ID
                entity-type: minecraft:zombie
                """, "id", "invalid mob ID 'Bad ID'");
        assertRejected(caseDir(tempDir, 6), """
                schema-version: 1
                id: example
                entity-type: minecraft:zombie
                """, "id", "invalid mob ID 'example'");
        assertRejected(caseDir(tempDir, 7), """
                schema-version: 1
                id: example:test
                """, "entity-type", "required field is missing");
        assertRejected(caseDir(tempDir, 8), """
                schema-version: 1
                id: example:test
                entity-type: 5
                """, "entity-type", "must be a string");
        assertRejected(caseDir(tempDir, 9), """
                schema-version: 1
                id: example:test
                entity-type: zombie
                """, "entity-type", "unsupported vanilla entity type 'zombie'");
        assertRejected(caseDir(tempDir, 10), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:not_a_mob
                """, "entity-type", "unsupported vanilla entity type 'minecraft:not_a_mob'");
        assertRejected(caseDir(tempDir, 11), """
                schema-version: 1
                id: example:test
                entity-type: example:zombie
                """, "entity-type", "unsupported vanilla entity type 'example:zombie'");
    }

    @Test
    void rejectsUnknownFieldsWrongTypesAndNonStringKeys() throws IOException {
        assertRejected(caseDir(tempDir, 0), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                mystery: true
                """, "mob 'example:test'", "mystery", "unknown field");
        assertRejected(caseDir(tempDir, 1), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                display-name: 5
                """, "display-name", "must be a string");
        assertRejected(caseDir(tempDir, 2), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                attributes: []
                """, "attributes", "must be a mapping");
        assertRejected(caseDir(tempDir, 3), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                attributes:
                  minecraft:armor: high
                """, "attributes.minecraft:armor", "must be a number");
        assertRejected(caseDir(tempDir, 4), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                equipment: []
                """, "equipment", "must be a mapping");
        assertRejected(caseDir(tempDir, 5), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                equipment:
                  main-hand: 5
                """, "equipment.main-hand", "must be a string");
        assertRejected(caseDir(tempDir, 6), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                drops: {}
                """, "drops", "must be a list");
        assertRejected(caseDir(tempDir, 7), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                boss: hard
                """, "boss", "must be a mapping");
        assertRejected(caseDir(tempDir, 8), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                1: value
                """, "field names must be strings");
        assertRejected(caseDir(tempDir, 9), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                attributes:
                  1: 2.0
                """, "attributes", "field names must be strings");
    }

    @Test
    void rejectsDuplicateKeysMalformedYamlUnsafeTagsAndMultipleDocuments() throws IOException {
        assertRejected(caseDir(tempDir, 0), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                display-name: one
                display-name: two
                """, "mob.yml", "invalid YAML");
        assertRejected(caseDir(tempDir, 1), """
                schema-version: 1
                id: example:test
                entity-type: "
                """, "mob.yml", "invalid YAML");
        assertRejected(caseDir(tempDir, 2), "", "mob.yml", "invalid YAML", "empty");
        assertRejected(caseDir(tempDir, 3), """
                schema-version: 1
                id: example:one
                entity-type: minecraft:zombie
                ---
                schema-version: 1
                id: example:two
                entity-type: minecraft:zombie
                """, "mob.yml", "invalid YAML");
        assertRejected(caseDir(tempDir, 4), """
                - schema-version
                - 1
                """, "root", "must be a YAML mapping");
        write(caseDir(tempDir, 5), "mob.yml", """
                schema-version: 1
                id: example:tagged
                entity-type: !!java.net.URL ["http://127.0.0.1/"]
                """);
        MobLoadOutcome tagOutcome = new MobDefinitionLoader(MobLimits.defaults())
                .loadDirectory(caseDir(tempDir, 5));
        assertFalse(tagOutcome.success());
        assertTrue(tagOutcome.errors().stream().noneMatch(
                error -> error.contains("Exception in thread")));
    }

    @Test
    void rejectsInvalidDisplayNameAndCountsCodePoints() throws IOException {
        assertRejected(caseDir(tempDir, 0), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                display-name: "   "
                """, "display-name", "must not be blank");
        assertRejected(caseDir(tempDir, 1), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                display-name: "%s"
                """.formatted("a".repeat(65)), "display-name", "at most 64 code points");
        assertRejected(caseDir(tempDir, 2), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                display-name: "bad\u00a7name"
                """, "display-name", "plain text without control or formatting characters");

        Path dir = tempDir.resolve("boundary-name");
        write(dir, "mob.yml", """
                schema-version: 1
                id: example:emoji
                entity-type: minecraft:zombie
                display-name: "%s"
                """.formatted("\uD83D\uDE00".repeat(64)));
        MobLoadOutcome outcome = new MobDefinitionLoader(MobLimits.defaults()).loadDirectory(dir);
        assertTrue(outcome.success(), () -> "errors: " + outcome.errors());
        assertEquals(64, outcome.definitions().get("example:emoji").displayName()
                .codePointCount(0, outcome.definitions().get("example:emoji").displayName().length()));
    }

    @Test
    void rejectsInvalidAttributesAndAcceptsBoundaries() throws IOException {
        assertRejected(caseDir(tempDir, 0), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                attributes:
                  minecraft:luck: 1.0
                """, "attributes.minecraft:luck", "unsupported attribute ID");
        assertRejected(caseDir(tempDir, 1), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                attributes:
                  minecraft:armor: .nan
                """, "attributes.minecraft:armor", "must be finite");
        assertRejected(caseDir(tempDir, 2), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                attributes:
                  minecraft:armor: .inf
                """, "attributes.minecraft:armor", "must be finite");
        assertRejected(caseDir(tempDir, 3), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                attributes:
                  minecraft:max_health: 0.0
                """, "attributes.minecraft:max_health", "must be between 1.0 and 1024.0");
        assertRejected(caseDir(tempDir, 4), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                attributes:
                  minecraft:max_health: 1024.1
                """, "attributes.minecraft:max_health", "must be between 1.0 and 1024.0");
        assertRejected(caseDir(tempDir, 5), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                attributes:
                  minecraft:armor: 31.0
                """, "attributes.minecraft:armor", "must be between 0.0 and 30.0");
        assertRejected(caseDir(tempDir, 6), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                attributes:
                  minecraft:knockback_resistance: 1.1
                """, "attributes.minecraft:knockback_resistance",
                "must be between 0.0 and 1.0");

        Path maxDir = tempDir.resolve("attribute-max");
        write(maxDir, "max.yml", """
                schema-version: 1
                id: example:max
                entity-type: minecraft:zombie
                attributes:
                  minecraft:max_health: 1024.0
                  minecraft:movement_speed: 10.0
                  minecraft:attack_damage: 2048.0
                  minecraft:attack_speed: 1024.0
                  minecraft:armor: 30.0
                  minecraft:armor_toughness: 20.0
                  minecraft:knockback_resistance: 1.0
                  minecraft:follow_range: 2048.0
                """);
        write(maxDir, "min.yml", """
                schema-version: 1
                id: example:min
                entity-type: minecraft:zombie
                attributes:
                  minecraft:max_health: 1.0
                  minecraft:movement_speed: 0.0
                  minecraft:attack_damage: 0.0
                  minecraft:attack_speed: 0.0
                  minecraft:armor: 0.0
                  minecraft:armor_toughness: 0.0
                  minecraft:knockback_resistance: 0.0
                  minecraft:follow_range: 0.0
                """);
        MobLoadOutcome outcome = new MobDefinitionLoader(MobLimits.defaults()).loadDirectory(maxDir);
        assertTrue(outcome.success(), () -> "errors: " + outcome.errors());
        assertEquals(8, outcome.definitions().get("example:max").attributes().size());
        assertEquals(8, outcome.definitions().get("example:min").attributes().size());
    }

    @Test
    void rejectsInvalidEquipmentAndAcceptsAllSupportedSlots() throws IOException {
        assertRejected(caseDir(tempDir, 0), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                equipment:
                  hat: minecraft:iron_helmet
                """, "equipment.hat", "unsupported equipment slot");
        assertRejected(caseDir(tempDir, 1), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                equipment:
                  main-hand: iron_sword
                """, "equipment.main-hand", "invalid item identifier");
        assertRejected(caseDir(tempDir, 2), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                equipment:
                  main-hand: minecraft:Iron_Sword
                """, "equipment.main-hand", "invalid item identifier");
        assertRejected(caseDir(tempDir, 3), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                equipment:
                  main-hand: example:sword
                """, "equipment.main-hand", "invalid item identifier");

        Path dir = tempDir.resolve("equipment");
        write(dir, "slots.yml", """
                schema-version: 1
                id: example:armored
                entity-type: minecraft:zombie
                equipment:
                  main-hand: minecraft:iron_sword
                  off-hand: minecraft:shield
                  head: minecraft:iron_helmet
                  chest: minecraft:iron_chestplate
                  legs: minecraft:iron_leggings
                  feet: minecraft:iron_boots
                """);
        MobLoadOutcome outcome = new MobDefinitionLoader(MobLimits.defaults()).loadDirectory(dir);
        assertTrue(outcome.success(), () -> "errors: " + outcome.errors());
        assertEquals(6, outcome.definitions().get("example:armored").equipment().size());
        assertEquals("minecraft:shield",
                outcome.definitions().get("example:armored")
                        .equipment().get(MobEquipmentSlot.OFF_HAND));
    }

    @Test
    void rejectsInvalidDropEntriesAndAcceptsEmptyList() throws IOException {
        assertRejected(caseDir(tempDir, 0), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                drops:
                  - example:bone
                """, "drops[0]", "must be a mapping");
        assertRejected(caseDir(tempDir, 1), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                drops:
                  - id: example:bone
                    item: minecraft:bone
                    weight: 1.0
                    min-quantity: 1
                    max-quantity: 1
                    extra: 1
                """, "drops[0].extra", "unknown field");
        assertRejected(caseDir(tempDir, 2), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                drops:
                  - item: minecraft:bone
                    weight: 1.0
                    min-quantity: 1
                    max-quantity: 1
                """, "drops[0].id", "required field is missing");
        assertRejected(caseDir(tempDir, 3), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                drops:
                  - id: example:bone
                    weight: 1.0
                    min-quantity: 1
                    max-quantity: 1
                """, "drops[0].item", "required field is missing");
        assertRejected(caseDir(tempDir, 4), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                drops:
                  - id: example:bone
                    item: minecraft:bone
                    min-quantity: 1
                    max-quantity: 1
                """, "drops[0].weight", "required field is missing");
        assertRejected(caseDir(tempDir, 5), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                drops:
                  - id: Bad ID
                    item: minecraft:bone
                    weight: 1.0
                    min-quantity: 1
                    max-quantity: 1
                """, "drops[0].id", "invalid drop entry ID");
        assertRejected(caseDir(tempDir, 6), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                drops:
                  - id: example:bone
                    item: example:bone
                    weight: 1.0
                    min-quantity: 1
                    max-quantity: 1
                """, "drops[0].item", "invalid item identifier");
        assertRejected(caseDir(tempDir, 7), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                drops:
                  - id: example:bone
                    item: minecraft:bone
                    weight: 0.0
                    min-quantity: 1
                    max-quantity: 1
                """, "drops[0].weight", "must be greater than 0 and at most 100000.0");
        assertRejected(caseDir(tempDir, 8), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                drops:
                  - id: example:bone
                    item: minecraft:bone
                    weight: -1.0
                    min-quantity: 1
                    max-quantity: 1
                """, "drops[0].weight", "must be greater than 0 and at most 100000.0");
        assertRejected(caseDir(tempDir, 9), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                drops:
                  - id: example:bone
                    item: minecraft:bone
                    weight: .nan
                    min-quantity: 1
                    max-quantity: 1
                """, "drops[0].weight", "must be finite");
        assertRejected(caseDir(tempDir, 10), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                drops:
                  - id: example:bone
                    item: minecraft:bone
                    weight: 100000.1
                    min-quantity: 1
                    max-quantity: 1
                """, "drops[0].weight", "must be greater than 0 and at most 100000.0");
        assertRejected(caseDir(tempDir, 11), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                drops:
                  - id: example:bone
                    item: minecraft:bone
                    weight: 1.0
                    min-quantity: 0
                    max-quantity: 1
                """, "drops[0].min-quantity", "must be between 1 and 64");
        assertRejected(caseDir(tempDir, 12), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                drops:
                  - id: example:bone
                    item: minecraft:bone
                    weight: 1.0
                    min-quantity: 1
                    max-quantity: 65
                """, "drops[0].max-quantity", "must be between 1 and 64");
        assertRejected(caseDir(tempDir, 13), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                drops:
                  - id: example:bone
                    item: minecraft:bone
                    weight: 1.0
                    min-quantity: 1.0
                    max-quantity: 1
                """, "drops[0].min-quantity", "must be an integer");
        assertRejected(caseDir(tempDir, 14), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                drops:
                  - id: example:bone
                    item: minecraft:bone
                    weight: 1.0
                    min-quantity: 3
                    max-quantity: 2
                """, "drops[0].max-quantity", "must not be less than min-quantity (3)");
        assertRejected(caseDir(tempDir, 15), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                drops:
                  - id: example:bone
                    item: minecraft:bone
                    weight: 1.0
                    min-quantity: 1
                    max-quantity: 1
                  - id: example:bone
                    item: minecraft:arrow
                    weight: 1.0
                    min-quantity: 1
                    max-quantity: 1
                """, "drops[1].id", "duplicate drop entry ID 'example:bone'");
        assertRejected(caseDir(tempDir, 16), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:zombie
                drops:
                  - 1: value
                """, "drops[0]", "field names must be strings");

        StringBuilder many = new StringBuilder("""
                schema-version: 1
                id: example:many
                entity-type: minecraft:zombie
                drops:
                """);
        for (int index = 0; index < 65; index++) {
            many.append(cropEntry(index));
        }
        assertRejected(caseDir(tempDir, 17), many.toString(),
                "drops", "contains 65 entries; maximum is 64");

        Path emptyList = tempDir.resolve("empty-drops");
        write(emptyList, "mob.yml", """
                schema-version: 1
                id: example:nodrops
                entity-type: minecraft:zombie
                drops: []
                """);
        MobLoadOutcome outcome =
                new MobDefinitionLoader(MobLimits.defaults()).loadDirectory(emptyList);
        assertTrue(outcome.success(), () -> "errors: " + outcome.errors());
        assertTrue(outcome.definitions().get("example:nodrops").drops().isEmpty());
    }

    @Test
    void rejectsInvalidBossConfigurationAndAcceptsBoundaries() throws IOException {
        assertRejected(caseDir(tempDir, 0), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:wither
                boss: {}
                """, "boss.transition-threshold", "required field is missing",
                "boss.transition-cooldown-ticks", "required field is missing");
        assertRejected(caseDir(tempDir, 1), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:wither
                boss:
                  transition-threshold: 0.5
                  transition-cooldown-ticks: 0
                  extra: 1
                """, "boss.extra", "unknown field");
        assertRejected(caseDir(tempDir, 2), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:wither
                boss:
                  transition-threshold: 0.0
                  transition-cooldown-ticks: 0
                """, "boss.transition-threshold", "must be strictly between 0 and 1");
        assertRejected(caseDir(tempDir, 3), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:wither
                boss:
                  transition-threshold: 1.0
                  transition-cooldown-ticks: 0
                """, "boss.transition-threshold", "must be strictly between 0 and 1");
        assertRejected(caseDir(tempDir, 4), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:wither
                boss:
                  transition-threshold: 1.1
                  transition-cooldown-ticks: 0
                """, "boss.transition-threshold", "must be strictly between 0 and 1");
        assertRejected(caseDir(tempDir, 5), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:wither
                boss:
                  transition-threshold: .nan
                  transition-cooldown-ticks: 0
                """, "boss.transition-threshold", "must be finite");
        assertRejected(caseDir(tempDir, 6), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:wither
                boss:
                  transition-threshold: high
                  transition-cooldown-ticks: 0
                """, "boss.transition-threshold", "must be a number");
        assertRejected(caseDir(tempDir, 7), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:wither
                boss:
                  transition-threshold: 0.5
                  transition-cooldown-ticks: -1
                """, "boss.transition-cooldown-ticks", "must be between 0 and 1200000");
        assertRejected(caseDir(tempDir, 8), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:wither
                boss:
                  transition-threshold: 0.5
                  transition-cooldown-ticks: 1200001
                """, "boss.transition-cooldown-ticks", "must be between 0 and 1200000");
        assertRejected(caseDir(tempDir, 9), """
                schema-version: 1
                id: example:test
                entity-type: minecraft:wither
                boss:
                  transition-threshold: 0.5
                  transition-cooldown-ticks: 1.5
                """, "boss.transition-cooldown-ticks", "must be an integer");

        Path dir = tempDir.resolve("boss-boundaries");
        write(dir, "min.yml", """
                schema-version: 1
                id: example:boss_min
                entity-type: minecraft:wither
                boss:
                  transition-threshold: 0.001
                  transition-cooldown-ticks: 0
                """);
        write(dir, "max.yml", """
                schema-version: 1
                id: example:boss_max
                entity-type: minecraft:ender_dragon
                boss:
                  transition-threshold: 0.999
                  transition-cooldown-ticks: 1200000
                """);
        MobLoadOutcome outcome = new MobDefinitionLoader(MobLimits.defaults()).loadDirectory(dir);
        assertTrue(outcome.success(), () -> "errors: " + outcome.errors());
        assertEquals(new BossConfig(0.001, 0),
                outcome.definitions().get("example:boss_min").boss());
        assertEquals(new BossConfig(0.999, 1_200_000),
                outcome.definitions().get("example:boss_max").boss());
    }

    @Test
    void enforcesFileCountDefinitionSizeFileSizeCodePointAndAliasLimits() throws IOException {
        Path threeFiles = tempDir.resolve("three-files");
        write(threeFiles, "one.yml", "schema-version: 1\nid: example:one\nentity-type: minecraft:zombie\n");
        write(threeFiles, "two.yml", "schema-version: 1\nid: example:two\nentity-type: minecraft:zombie\n");
        write(threeFiles, "three.yml", "schema-version: 1\nid: example:three\nentity-type: minecraft:zombie\n");
        MobLoadOutcome fileLimit = new MobDefinitionLoader(
                limits(2, 64, 64 * 1024, 64 * 1024, 20)).loadDirectory(threeFiles);
        assertFalse(fileLimit.success());
        assertTrue(String.join("\n", fileLimit.errors())
                .contains("contains 3 .yml files; maximum is 2"));
        MobLoadOutcome definitionLimit = new MobDefinitionLoader(
                limits(64, 2, 64 * 1024, 64 * 1024, 20)).loadDirectory(threeFiles);
        assertFalse(definitionLimit.success());
        assertTrue(String.join("\n", definitionLimit.errors())
                .contains("contains 3 mob definitions; maximum is 2"));

        Path bytesDir = tempDir.resolve("bytes");
        write(bytesDir, "mob.yml", VALID_FULL);
        MobLoadOutcome bytesOutcome = new MobDefinitionLoader(
                limits(64, 64, 16, 64 * 1024, 20)).loadDirectory(bytesDir);
        assertFalse(bytesOutcome.success());
        assertTrue(String.join("\n", bytesOutcome.errors())
                .contains("input exceeds the limit of 16 bytes"));

        Path codePointDir = tempDir.resolve("code-points");
        write(codePointDir, "mob.yml", VALID_FULL);
        MobLoadOutcome codePointOutcome = new MobDefinitionLoader(
                limits(64, 64, 64 * 1024, 10, 20)).loadDirectory(codePointDir);
        assertFalse(codePointOutcome.success());
        assertTrue(String.join("\n", codePointOutcome.errors()).contains("10 code points"));

        Path aliasDir = tempDir.resolve("aliases");
        write(aliasDir, "mob.yml", """
                schema-version: 1
                id: example:aliased
                entity-type: minecraft:zombie
                extra: &base
                  nested: 1
                copy-one: *base
                copy-two: *base
                copy-three: *base
                """);
        MobLoadOutcome aliasOutcome = new MobDefinitionLoader(
                limits(64, 64, 64 * 1024, 64 * 1024, 2)).loadDirectory(aliasDir);
        assertFalse(aliasOutcome.success(), "aliases over the configured limit must be rejected");
        assertTrue(String.join("\n", aliasOutcome.errors()).toLowerCase().contains("alias"),
                String.join("\n", aliasOutcome.errors()));
    }

    @Test
    void boundsReportedErrorsAndReportsActionableContext() throws IOException {
        StringBuilder yaml = new StringBuilder("""
                schema-version: 1
                id: example:many-errors
                entity-type: minecraft:zombie
                """);
        for (int index = 0; index < 80; index++) {
            yaml.append("unknown-field-").append(index).append(": 1\n");
        }
        assertRejected(caseDir(tempDir, 0), yaml.toString(), "additional errors omitted");
        Path manyDir = caseDir(tempDir, 0);
        MobLoadOutcome manyOutcome =
                new MobDefinitionLoader(MobLimits.defaults()).loadDirectory(manyDir);
        assertTrue(manyOutcome.errors().size() <= MobDefinitionLoader.MAX_REPORTED_ERRORS + 1);

        assertRejected(caseDir(tempDir, 1), """
                schema-version: 1
                id: example:broken
                entity-type: minecraft:zombie
                attributes:
                  minecraft:armor: 31.0
                """, "mob.yml: mob 'example:broken': attributes.minecraft:armor: "
                + "must be between 0.0 and 30.0");

        assertRejected(caseDir(tempDir, 2), """
                schema-version: 2
                id: example:broken
                entity-type: minecraft:zombie
                """, "mob.yml: schema-version: unsupported schema-version 2 (supported: 1)");
    }

    @Test
    void ignoresNonYmlFilesAndNestedDirectories() throws IOException {
        Path dir = tempDir.resolve("ignored");
        write(dir, "valid.yml", MINIMAL);
        write(dir, "notes.txt", "schema-version: 1\nthis is: [not, loaded");
        write(dir, "nested/other.yml",
                "schema-version: 1\nid: example:nested\nentity-type: minecraft:zombie\n");
        MobLoadOutcome outcome = new MobDefinitionLoader(MobLimits.defaults()).loadDirectory(dir);
        assertTrue(outcome.success(), () -> "errors: " + outcome.errors());
        assertEquals(List.of("example:minimal"), new ArrayList<>(outcome.definitions().keySet()));
    }
}
