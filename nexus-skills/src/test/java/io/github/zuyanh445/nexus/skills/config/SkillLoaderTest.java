package io.github.zuyanh445.nexus.skills.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.skills.SkillLimits;
import io.github.zuyanh445.nexus.skills.engine.ChainAction;
import io.github.zuyanh445.nexus.skills.engine.DelayAction;
import io.github.zuyanh445.nexus.skills.engine.SimpleActionRegistry;
import io.github.zuyanh445.nexus.skills.engine.SimpleConditionRegistry;
import io.github.zuyanh445.nexus.skills.engine.SimpleTargetSelectorRegistry;
import io.github.zuyanh445.nexus.skills.engine.SimpleTriggerRegistry;
import io.github.zuyanh445.nexus.skills.engine.SkillCatalog;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SkillLoaderTest {

    @TempDir
    Path tempDir;

    private record LoaderContext(SkillLoader loader) {
    }

    private static SkillLoader loader(SkillLimits limits) {
        SimpleTriggerRegistry triggers = new SimpleTriggerRegistry();
        SimpleConditionRegistry conditions = new SimpleConditionRegistry();
        SimpleTargetSelectorRegistry targets = new SimpleTargetSelectorRegistry();
        SimpleActionRegistry actions = new SimpleActionRegistry();
        BuiltinTypes.registerAll(triggers, conditions, targets, actions);
        return new SkillLoader(limits, triggers, conditions, targets, actions);
    }

    private static SkillLoader loader() {
        return loader(SkillLimits.defaults());
    }

    private static void assertError(List<String> errors, String... fragments) {
        for (String error : errors) {
            boolean matches = true;
            for (String fragment : fragments) {
                if (!error.contains(fragment)) {
                    matches = false;
                    break;
                }
            }
            if (matches) {
                return;
            }
        }
        throw new AssertionError("No error contains " + List.of(fragments) + "; errors: " + errors);
    }

    @Test
    void parsesValidSkillDefinitionAndChainReferences() {
        String yaml = """
                schema-version: 1
                skills:
                  flame-strike:
                    trigger: MANUAL
                    cooldown-ticks: 20
                    conditions:
                      - type: CHANCE
                        chance: 0.5
                      - type: ALWAYS
                    target: NEARBY_ENTITIES
                    target-options:
                      radius: 5.0
                      limit: 4
                    actions:
                      - type: MESSAGE
                        text: hello
                      - type: DELAY
                        ticks: 10
                      - type: CHAIN
                        skill: follow-up
                  follow-up:
                    trigger: MANUAL
                    target: SELF
                    actions:
                      - type: SOUND
                        sound: entity.player.levelup
                """;
        SkillLoader.FileParse result = loader().parseDocument("skills.yml", yaml);
        assertEquals(List.of(), result.errors());
        assertEquals(2, result.skills().size());

        SkillLoader.ParsedSkill first = result.skills().get(0);
        assertEquals("flame-strike", first.definition().id());
        assertEquals("MANUAL", first.definition().trigger());
        assertEquals(20, first.definition().cooldownTicks());
        assertEquals("NEARBY_ENTITIES", first.definition().targetSelector());
        assertEquals(2, first.definition().conditionCount());
        assertEquals(3, first.definition().actionCount());
        assertEquals("skills.yml", first.definition().source());
        assertTrue(first.actionList().get(1) instanceof DelayAction);
        assertEquals(10, ((DelayAction) first.actionList().get(1)).ticks());
        assertTrue(first.actionList().get(2) instanceof ChainAction);
        assertEquals("follow-up", ((ChainAction) first.actionList().get(2)).skillId());
        assertEquals(List.of(new SkillLoader.PendingChainRef(
                "skills.yml", "flame-strike", "actions[2].skill", "follow-up")), result.chainRefs());
    }

    @Test
    void rejectsMissingRequiredFieldsWithFileSkillAndField() {
        String yaml = """
                schema-version: 1
                skills:
                  broken:
                    description: nope
                """;
        SkillLoader.FileParse result = loader().parseDocument("test.yml", yaml);
        assertTrue(result.skills().isEmpty());
        assertFalse(result.errors().isEmpty());
        assertError(result.errors(), "test.yml", "skill 'broken'", "trigger", "required field is missing");
        assertError(result.errors(), "test.yml", "skill 'broken'", "target", "required field is missing");
        assertError(result.errors(), "test.yml", "skill 'broken'", "actions", "required field is missing");
        assertError(result.errors(), "test.yml", "skill 'broken'", "description", "unknown field");
    }

    @Test
    void rejectsUnknownActionConditionTargetAndTriggerTypes() {
        String yaml = """
                schema-version: 1
                skills:
                  bad-action:
                    trigger: MANUAL
                    target: SELF
                    actions:
                      - type: TELEPORT_ALL
                  bad-condition:
                    trigger: MANUAL
                    target: SELF
                    conditions:
                      - type: MAYBE
                    actions:
                      - type: SOUND
                        sound: entity.player.levelup
                  bad-target:
                    trigger: MANUAL
                    target: EVERYONE
                    actions:
                      - type: SOUND
                        sound: entity.player.levelup
                  bad-trigger:
                    trigger: ON_SLEEP
                    target: SELF
                    actions:
                      - type: SOUND
                        sound: entity.player.levelup
                """;
        SkillLoader.FileParse result = loader().parseDocument("types.yml", yaml);
        assertTrue(result.skills().isEmpty());
        assertError(result.errors(), "types.yml", "skill 'bad-action'",
                "actions[0].type", "unknown action type 'TELEPORT_ALL'");
        assertError(result.errors(), "types.yml", "skill 'bad-condition'",
                "conditions[0].type", "unknown condition type 'MAYBE'");
        assertError(result.errors(), "types.yml", "skill 'bad-target'",
                "target", "unknown target selector 'EVERYONE'");
        assertError(result.errors(), "types.yml", "skill 'bad-trigger'",
                "trigger", "unknown trigger 'ON_SLEEP'");
    }

    @Test
    void rejectsWrongTypesUnknownFieldsAndOutOfRangeValues() {
        String yaml = """
                schema-version: 1
                unlocked: true
                skills:
                  bad-radius:
                    trigger: MANUAL
                    target: PLAYERS_NEARBY
                    target-options:
                      radius: 0
                      limit: 3
                    actions:
                      - type: SOUND
                        sound: entity.player.levelup
                  extra-options:
                    trigger: MANUAL
                    target: PLAYERS_NEARBY
                    target-options:
                      radius: 5
                      extra: 1
                    actions:
                      - type: SOUND
                        sound: entity.player.levelup
                  bad-chance:
                    trigger: MANUAL
                    target: SELF
                    conditions:
                      - type: CHANCE
                        chance: 1.5
                    actions:
                      - type: SOUND
                        sound: entity.player.levelup
                  extra-condition:
                    trigger: MANUAL
                    target: SELF
                    conditions:
                      - type: ALWAYS
                        extra: x
                    actions:
                      - type: SOUND
                        sound: entity.player.levelup
                  bad-particle:
                    trigger: MANUAL
                    target: SELF
                    actions:
                      - type: PARTICLE
                        particle: "flame!"
                  bad-values:
                    trigger: MANUAL
                    target: SELF
                    actions:
                      - type: DAMAGE
                        amount: high
                      - type: HEAL
                        amount: -1
                      - type: DELAY
                        ticks: 999999
                      - type: PARTICLE
                        particle: flame
                        count: 0
                      - type: POTION
                        effect: speed
                        duration: 0
                      - type: SOUND
                        sound: entity.player.levelup
                        pitch: 3.0
                      - type: TELEPORT
                        offset-x: .nan
                      - type: TELEPORT
                        offset-y: 1
                        extra: 2
                """;
        SkillLoader.FileParse result = loader().parseDocument("test.yml", yaml);
        assertTrue(result.skills().isEmpty());
        assertError(result.errors(), "test.yml", "unlocked", "unknown field");
        assertError(result.errors(), "test.yml", "skill 'bad-radius'",
                "target-options.radius", "must be between 0.5 and 64");
        assertError(result.errors(), "test.yml", "skill 'extra-options'",
                "target-options.extra", "unknown field");
        assertError(result.errors(), "test.yml", "skill 'bad-chance'",
                "conditions[0].chance", "must be between 0 and 1");
        assertError(result.errors(), "test.yml", "skill 'extra-condition'",
                "conditions[0].extra", "unknown field");
        assertError(result.errors(), "test.yml", "skill 'bad-values'",
                "actions[0].amount", "must be a number");
        assertError(result.errors(), "test.yml", "skill 'bad-values'",
                "actions[1].amount", "must be between 0.01 and 1000000");
        assertError(result.errors(), "test.yml", "skill 'bad-values'",
                "actions[2].ticks", "must be between 1 and 1200");
        assertError(result.errors(), "test.yml", "skill 'bad-particle'",
                "actions[0].particle", "particle name");
        assertError(result.errors(), "test.yml", "skill 'bad-values'",
                "actions[3].count", "must be between 1 and 1000");
        assertError(result.errors(), "test.yml", "skill 'bad-values'",
                "actions[4].duration", "must be between 1 and 72000");
        assertError(result.errors(), "test.yml", "skill 'bad-values'",
                "actions[5].pitch", "must be between 0.5 and 2");
        assertError(result.errors(), "test.yml", "skill 'bad-values'",
                "actions[6].offset-x", "must be a finite number");
        assertError(result.errors(), "test.yml", "skill 'bad-values'",
                "actions[7].extra", "unknown field");
    }

    @Test
    void rejectsInvalidRootStructureAndSkillIds() {
        SkillLoader loader = loader();
        assertError(loader.parseDocument("a.yml", "- not\n- mapping\n").errors(),
                "a.yml", "root must be a YAML mapping");
        assertError(loader.parseDocument("b.yml", "skills: {}\n").errors(),
                "b.yml", "schema-version", "required field is missing");
        assertError(loader.parseDocument("c.yml", "schema-version: 2\nskills: {}\n").errors(),
                "c.yml", "schema-version", "unsupported schema-version 2");
        assertError(loader.parseDocument("d.yml", "schema-version: one\nskills: {}\n").errors(),
                "d.yml", "schema-version", "must be an integer");
        assertError(loader.parseDocument("e.yml", "schema-version: 1\nskills: []\n").errors(),
                "e.yml", "skills", "must be a mapping");
        assertError(loader.parseDocument("f.yml", "schema-version: 1\nskills:\n  Bad_ID:\n    trigger: MANUAL\n").errors(),
                "f.yml", "invalid skill ID 'Bad_ID'");
        assertError(loader.parseDocument("g.yml", "schema-version: 1\nskills:\n  broken: text\n").errors(),
                "g.yml", "skill 'broken'", "must be a mapping");
        assertError(loader.parseDocument("h.yml", "schema-version: 1\nskills:\n  empty:\n    trigger: MANUAL\n    target: SELF\n    actions: []\n").errors(),
                "h.yml", "skill 'empty'", "actions", "at least one action");
    }

    @Test
    void rejectsInvalidYamlSyntaxDuplicateKeysAndTags() {
        SkillLoader loader = loader();
        assertError(loader.parseDocument("syntax.yml", "schema-version: [\n").errors(),
                "syntax.yml", "invalid YAML");
        assertError(loader.parseDocument("dupe.yml", "schema-version: 1\nschema-version: 1\nskills: {}\n").errors(),
                "dupe.yml", "invalid YAML");
        assertError(loader.parseDocument("multi.yml", "schema-version: 1\n---\nschema-version: 1\n").errors(),
                "multi.yml", "invalid YAML", "multiple YAML documents");
        assertError(loader.parseDocument("empty.yml", "").errors(),
                "empty.yml", "invalid YAML", "empty");
        assertError(loader.parseDocument("tag.yml", "schema-version: !!java.lang.Runtime {}\nskills: {}\n").errors(),
                "tag.yml", "invalid YAML");
    }

    @Test
    void rejectsTooManyActionsAndSelectorOptionsAboveEngineLimit() {
        SkillLimits limits = new SkillLimits(2, 2, 2, 2, 10L);
        SkillLoader loader = loader(limits);
        String yaml = """
                schema-version: 1
                skills:
                  too-many-actions:
                    trigger: MANUAL
                    target: SELF
                    actions:
                      - type: SOUND
                        sound: entity.player.levelup
                      - type: SOUND
                        sound: entity.player.levelup
                      - type: SOUND
                        sound: entity.player.levelup
                  bad-limit:
                    trigger: MANUAL
                    target: NEARBY_ENTITIES
                    target-options:
                      radius: 5
                      limit: 3
                    actions:
                      - type: SOUND
                        sound: entity.player.levelup
                  missing-radius:
                    trigger: MANUAL
                    target: NEARBY_ENTITIES
                    actions:
                      - type: SOUND
                        sound: entity.player.levelup
                  too-long-delay:
                    trigger: MANUAL
                    target: SELF
                    actions:
                      - type: DELAY
                        ticks: 11
                """;
        SkillLoader.FileParse result = loader.parseDocument("limits.yml", yaml);
        assertTrue(result.skills().isEmpty());
        assertError(result.errors(), "limits.yml", "skill 'too-many-actions'",
                "actions", "exceeds maximum of 2 actions per execution");
        assertError(result.errors(), "limits.yml", "skill 'bad-limit'",
                "target-options.limit", "must be between 1 and 2");
        assertError(result.errors(), "limits.yml", "skill 'missing-radius'",
                "target-options.radius", "required field is missing");
        assertError(result.errors(), "limits.yml", "skill 'too-long-delay'",
                "actions[0].ticks", "must be between 1 and 10");
    }

    @Test
    void enforcesYamlSizeAndSkillCountBounds() {
        SkillLoader loader = loader();
        String oversized = "schema-version: 1\nskills: {}\n" + " ".repeat(SkillLoader.MAX_FILE_BYTES);
        assertError(loader.parseDocument("big.yml", oversized).errors(),
                "big.yml", "invalid YAML", "exceeds the limit");

        StringBuilder yaml = new StringBuilder("schema-version: 1\nskills:\n");
        for (int index = 0; index <= SkillLoader.MAX_SKILLS; index++) {
            yaml.append("  skill-").append(index).append(":\n")
                    .append("    trigger: MANUAL\n")
                    .append("    target: SELF\n")
                    .append("    actions:\n")
                    .append("      - type: SOUND\n")
                    .append("        sound: entity.player.levelup\n");
        }
        SkillLoader.FileParse result = loader.parseDocument("many.yml", yaml.toString());
        assertError(result.errors(), "many.yml", "skills", "skill count exceeds maximum");
    }

    @Test
    void loadsDirectoryAcrossFilesAndRejectsDuplicatesAndUnknownChains() throws Exception {
        SkillLoader loader = loader();
        Path dir = tempDir.resolve("skills");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("a.yml"), """
                schema-version: 1
                skills:
                  first:
                    trigger: MANUAL
                    target: SELF
                    actions:
                      - type: CHAIN
                        skill: second
                """, StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("b.yml"), """
                schema-version: 1
                skills:
                  second:
                    trigger: MANUAL
                    target: SELF
                    actions:
                      - type: SOUND
                        sound: entity.player.levelup
                """, StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("notes.txt"), "ignored", StandardCharsets.UTF_8);
        SkillLoadOutcome loaded = loader.loadDirectory(dir);
        assertTrue(loaded.success(), () -> "errors: " + loaded.errors());
        assertNotNull(loaded.catalog());
        assertEquals(2, loaded.catalog().size());

        Files.writeString(dir.resolve("c.yml"), """
                schema-version: 1
                skills:
                  first:
                    trigger: MANUAL
                    target: SELF
                    actions:
                      - type: SOUND
                        sound: entity.player.levelup
                """, StandardCharsets.UTF_8);
        SkillLoadOutcome duplicate = loader.loadDirectory(dir);
        assertFalse(duplicate.success());
        assertError(duplicate.errors(), "c.yml", "skill 'first'", "duplicate skill ID", "a.yml");

        Files.delete(dir.resolve("c.yml"));
        Files.writeString(dir.resolve("b.yml"), """
                schema-version: 1
                skills:
                  second:
                    trigger: MANUAL
                    target: SELF
                    actions:
                      - type: DELAY
                        ticks: 5
                """, StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("a.yml"), """
                schema-version: 1
                skills:
                  first:
                    trigger: MANUAL
                    target: SELF
                    actions:
                      - type: CHAIN
                        skill: missing
                """, StandardCharsets.UTF_8);
        SkillLoadOutcome unknownChain = loader.loadDirectory(dir);
        assertFalse(unknownChain.success());
        assertError(unknownChain.errors(), "a.yml", "skill 'first'",
                "actions[0].skill", "unknown skill 'missing'");
    }

    @Test
    void parsesAllExampleActionsAndConditions() {
        String yaml = """
                schema-version: 1
                skills:
                  everything:
                    trigger: MANUAL
                    target: TARGET
                    conditions:
                      - type: TARGET_EXISTS
                      - type: HEALTH_BELOW
                        health: 10
                      - type: HEALTH_ABOVE
                        health: 1
                    actions:
                      - type: MESSAGE
                        text: hello
                      - type: DAMAGE
                        amount: 2.5
                      - type: HEAL
                        amount: 1.5
                      - type: POTION
                        effect: minecraft:speed
                        duration: 100
                        amplifier: 1
                      - type: PARTICLE
                        particle: flame
                        count: 3
                        offset-x: 0.5
                        offset-y: 0.5
                        offset-z: 0.5
                        speed: 0.1
                      - type: SOUND
                        sound: minecraft:entity.player.levelup
                        volume: 0.8
                        pitch: 1.2
                      - type: TELEPORT
                        offset-x: 1
                        offset-y: 2
                        offset-z: 3
                """;
        SkillLoader.FileParse result = loader().parseDocument("all.yml", yaml);
        assertEquals(List.of(), result.errors());
        assertEquals(1, result.skills().size());
        assertEquals(3, result.skills().getFirst().definition().conditionCount());
        assertEquals(7, result.skills().getFirst().definition().actionCount());
        assertNotNull(result.skills().getFirst().selector());
        SkillCatalog catalog = new SkillCatalog(List.of(new io.github.zuyanh445.nexus.skills.engine.CompiledSkill(
                result.skills().getFirst().definition(),
                result.skills().getFirst().selector(),
                result.skills().getFirst().conditions(),
                result.skills().getFirst().actionList())));
        assertEquals(1, catalog.size());
    }
}
