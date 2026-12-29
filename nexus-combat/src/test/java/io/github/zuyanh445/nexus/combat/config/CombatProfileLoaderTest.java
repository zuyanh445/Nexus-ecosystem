package io.github.zuyanh445.nexus.combat.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.combat.DamageLimits;
import io.github.zuyanh445.nexus.api.combat.DamageProfile;
import io.github.zuyanh445.nexus.api.combat.DamageType;
import io.github.zuyanh445.nexus.combat.engine.CombatLimits;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CombatProfileLoaderTest {

    private static final String VALID_PROFILE = """
            schema-version: 1
            id: nexus:armored_target
            armor: 20.0
            resistances:
              physical: 0.0
              fire: 0.15
              ice: 0.10
              lightning: 0.0
              poison: 0.25
              arcane: 0.05
            limits:
              max-damage: 100000.0
              type-caps:
                fire: 5000.0
            """;

    @TempDir
    Path tempDir;

    private static Set<DamageType> builtInTypes() {
        return new LinkedHashSet<>(DamageType.builtIns());
    }

    private static CombatLimits limits(
            int maxProfiles,
            int maxProfileFiles,
            int maxProfileFileBytes,
            int maxProfileCodePoints,
            int maxProfileAliases) {
        CombatLimits defaults = CombatLimits.defaults();
        return new CombatLimits(
                defaults.maxModifiers(),
                defaults.maxDamageTypes(),
                maxProfiles,
                defaults.maxPendingApplications(),
                maxProfileFiles,
                maxProfileFileBytes,
                maxProfileCodePoints,
                maxProfileAliases,
                defaults.maxQueuedProfileTasks());
    }

    private static void write(Path dir, String fileName, String yaml) throws IOException {
        Path file = dir.resolve(fileName);
        Files.createDirectories(file.getParent());
        Files.writeString(file, yaml);
    }

    private static Path caseDir(Path base, int index) {
        return base.resolve("case-" + index);
    }

    private void assertRejected(Path dir, String yaml, String... fragments) throws IOException {
        assertRejected(dir, builtInTypes(), yaml, fragments);
    }

    private void assertRejected(Path dir, Set<DamageType> supported, String yaml, String... fragments)
            throws IOException {
        write(dir, "profile.yml", yaml);
        ProfileLoadOutcome outcome = new CombatProfileLoader(CombatLimits.defaults())
                .loadDirectory(dir, supported);
        assertFalse(outcome.success(), "expected rejection but got profiles: " + outcome.profiles());
        assertNull(outcome.profiles());
        assertFalse(outcome.errors().isEmpty());
        String joined = String.join("\n", outcome.errors());
        for (String fragment : fragments) {
            assertTrue(joined.contains(fragment),
                    () -> "expected '" + fragment + "' in errors:\n" + joined);
        }
    }

    @Test
    void loadsFullProfileAndIncludesBuiltInDefault() throws IOException {
        Path dir = tempDir.resolve("profiles");
        write(dir, "armored.yml", VALID_PROFILE);
        ProfileLoadOutcome outcome = new CombatProfileLoader(CombatLimits.defaults())
                .loadDirectory(dir, builtInTypes());
        assertTrue(outcome.success(), () -> "errors: " + outcome.errors());
        assertEquals(2, outcome.profiles().size());
        assertEquals(DamageProfile.DEFAULT, outcome.profiles().get(DamageProfile.DEFAULT_ID));
        DamageProfile profile = outcome.profiles().get("nexus:armored_target");
        assertEquals(20.0, profile.armor());
        assertEquals(0.0, profile.resistance(DamageType.PHYSICAL));
        assertEquals(0.15, profile.resistance(DamageType.FIRE));
        assertEquals(0.25, profile.resistance(DamageType.POISON));
        assertEquals(0.05, profile.resistance(DamageType.ARCANE));
        assertEquals(0.10, profile.resistance(DamageType.ICE), 1.0e-12);
        assertEquals(100000.0, profile.limits().maxDamage());
        assertEquals(5000.0, profile.limits().capFor(DamageType.FIRE));
        assertEquals(100000.0, profile.limits().capFor(DamageType.ICE));
    }

    @Test
    void emptyDirectorySucceedsWithOnlyDefaultProfile() throws IOException {
        Path dir = tempDir.resolve("profiles");
        ProfileLoadOutcome outcome = new CombatProfileLoader(CombatLimits.defaults())
                .loadDirectory(dir, builtInTypes());
        assertTrue(outcome.success(), () -> "errors: " + outcome.errors());
        assertEquals(Set.of(DamageProfile.DEFAULT_ID), outcome.profiles().keySet());
        assertTrue(Files.isDirectory(dir));
    }

    @Test
    void minimalProfileUsesDocumentedDefaults() throws IOException {
        Path dir = tempDir.resolve("profiles");
        write(dir, "minimal.yml", """
                schema-version: 1
                id: nexus:minimal
                """);
        ProfileLoadOutcome outcome = new CombatProfileLoader(CombatLimits.defaults())
                .loadDirectory(dir, builtInTypes());
        assertTrue(outcome.success(), () -> "errors: " + outcome.errors());
        DamageProfile profile = outcome.profiles().get("nexus:minimal");
        assertEquals(0.0, profile.armor());
        assertTrue(profile.resistances().isEmpty());
        assertEquals(DamageLimits.MAX_CAP, profile.limits().maxDamage());
        assertTrue(profile.limits().typeCaps().isEmpty());
    }

    @Test
    void rejectsMissingOrInvalidSchemaAndId() throws IOException {
        assertRejected(caseDir(tempDir, 0), """
                id: nexus:test
                """, "schema-version", "required field is missing");
        assertRejected(caseDir(tempDir, 1), """
                schema-version: 2
                id: nexus:test
                """, "schema-version", "unsupported schema-version 2");
        assertRejected(caseDir(tempDir, 2), """
                schema-version: '1'
                id: nexus:test
                """, "schema-version", "must be an integer");
        assertRejected(caseDir(tempDir, 3), """
                schema-version: 1
                """, "id", "required field is missing");
        assertRejected(caseDir(tempDir, 4), """
                schema-version: 1
                id: Bad ID
                """, "id", "invalid profile ID");
        assertRejected(caseDir(tempDir, 5), """
                schema-version: 1
                id: nexus
                """, "id", "invalid profile ID");
        assertRejected(caseDir(tempDir, 6), """
                schema-version: 1
                id: nexus:default
                """, "id", "reserved");
    }

    @Test
    void rejectsUnknownFieldsAndWrongTypes() throws IOException {
        assertRejected(caseDir(tempDir, 0), """
                schema-version: 1
                id: nexus:test
                mystery: true
                """, "mystery", "unknown field");
        assertRejected(caseDir(tempDir, 1), """
                schema-version: 1
                id: nexus:test
                armor: heavy
                """, "armor", "must be a number");
        assertRejected(caseDir(tempDir, 2), """
                schema-version: 1
                id: nexus:test
                armor: 1.0
                resistances: []
                """, "resistances", "must be a mapping");
        assertRejected(caseDir(tempDir, 3), """
                schema-version: 1
                id: nexus:test
                armor: 1.0
                resistances:
                  1: 0.5
                """, "resistances", "field names must be strings");
        assertRejected(caseDir(tempDir, 4), """
                schema-version: 1
                id: nexus:test
                armor: 1.0
                limits:
                  max-damage: 100
                  extra: 1
                """, "limits.extra", "unknown field");
        assertRejected(caseDir(tempDir, 5), """
                schema-version: 1
                id: nexus:test
                limits: many
                """, "limits", "must be a mapping");
        assertRejected(caseDir(tempDir, 6), """
                schema-version: 1
                id: nexus:test
                resistances:
                  physical: high
                """, "resistances.physical", "must be a number");
        assertRejected(caseDir(tempDir, 7), """
                schema-version: 1
                id: nexus:test
                limits:
                  type-caps:
                    fire: high
                """, "limits.type-caps.fire", "must be a number");
    }

    @Test
    void rejectsDuplicateKeysAndMalformedYamlDocuments() throws IOException {
        assertRejected(caseDir(tempDir, 0), """
                schema-version: 1
                id: nexus:test
                armor: 1.0
                armor: 2.0
                """, "profile.yml", "invalid YAML");
        assertRejected(caseDir(tempDir, 1), """
                schema-version: 1
                id: nexus:test
                armor: [
                """, "profile.yml", "invalid YAML");
        assertRejected(caseDir(tempDir, 2), "");
        assertRejected(caseDir(tempDir, 3), """
                - schema-version
                - 1
                """, "root must be a YAML mapping");
        assertRejected(caseDir(tempDir, 4), """
                schema-version: 1
                id: nexus:one
                ---
                schema-version: 1
                id: nexus:two
                """, "profile.yml", "invalid YAML");
        assertRejected(caseDir(tempDir, 5), """
                schema-version: 1
                id: nexus:test
                limits:
                  type-caps:
                    fire: 100.0
                    FIRE: 200.0
                """, "limits.type-caps.FIRE", "duplicate key for damage type 'FIRE'",
                "already defined by 'fire'");
        assertRejected(caseDir(tempDir, 6), """
                schema-version: 1
                id: nexus:test
                limits:
                  type-minimums:
                    'true': 5.0
                    'TRUE': 8.0
                """, "limits.type-minimums.TRUE", "duplicate key for damage type 'TRUE'",
                "already defined by 'true'");
        assertRejected(caseDir(tempDir, 7), """
                schema-version: 1
                id: nexus:test
                limits:
                  type-minimums:
                    fire: 5.0
                    " fire ": 8.0
                """, "limits.type-minimums", "duplicate key for damage type 'FIRE'",
                "already defined by 'fire'");
    }

    @Test
    void rejectsDuplicateNormalizedCustomDamageTypeKeys() throws IOException {
        DamageType custom = new DamageType("example:void");
        Set<DamageType> supported = builtInTypes();
        supported.add(custom);

        assertRejected(caseDir(tempDir, 0), supported, """
                schema-version: 1
                id: nexus:duplicate_custom_caps
                limits:
                  type-caps:
                    example:void: 100.0
                    EXAMPLE:VOID: 250.0
                """, "profile.yml: limits.type-caps.EXAMPLE:VOID",
                "duplicate key for damage type 'example:void'",
                "already defined by 'example:void'");

        assertRejected(caseDir(tempDir, 1), supported, """
                schema-version: 1
                id: nexus:duplicate_custom_minimums
                limits:
                  type-minimums:
                    example:void: 5.0
                    EXAMPLE:VOID: 10.0
                """, "profile.yml: limits.type-minimums.EXAMPLE:VOID",
                "duplicate key for damage type 'example:void'",
                "already defined by 'example:void'");
    }

    @Test
    void rejectsNonFiniteAndOutOfRangeNumbers() throws IOException {
        assertRejected(caseDir(tempDir, 0), """
                schema-version: 1
                id: nexus:test
                armor: .nan
                """, "armor", "must be finite");
        assertRejected(caseDir(tempDir, 1), """
                schema-version: 1
                id: nexus:test
                armor: .inf
                """, "armor", "must be finite");
        assertRejected(caseDir(tempDir, 2), """
                schema-version: 1
                id: nexus:test
                armor: -1
                """, "armor", "between 0 and");
        assertRejected(caseDir(tempDir, 3), """
                schema-version: 1
                id: nexus:test
                armor: 1000000.1
                """, "armor", "between 0 and");
        assertRejected(caseDir(tempDir, 4), """
                schema-version: 1
                id: nexus:test
                resistances:
                  fire: 1.1
                """, "resistances.fire", "between 0 and 1");
        assertRejected(caseDir(tempDir, 5), """
                schema-version: 1
                id: nexus:test
                resistances:
                  fire: -.inf
                """, "resistances.fire", "between 0 and 1");
        assertRejected(caseDir(tempDir, 6), """
                schema-version: 1
                id: nexus:test
                limits:
                  max-damage: .nan
                """, "limits.max-damage", "must be finite");
        assertRejected(caseDir(tempDir, 7), """
                schema-version: 1
                id: nexus:test
                limits:
                  max-damage: -5
                """, "limits.max-damage", "between 0 and");
        assertRejected(caseDir(tempDir, 8), """
                schema-version: 1
                id: nexus:test
                limits:
                  type-caps:
                    fire: -0.1
                """, "limits.type-caps.fire", "between 0 and");
        assertRejected(caseDir(tempDir, 9), """
                schema-version: 1
                id: nexus:test
                limits:
                  type-caps:
                    fire: .inf
                """, "limits.type-caps.fire", "between 0 and");
    }

    @Test
    void rejectsUnknownDamageTypesAndTrueResistance() throws IOException {
        assertRejected(caseDir(tempDir, 0), """
                schema-version: 1
                id: nexus:test
                resistances:
                  void: 0.5
                """, "resistances.void", "unsupported damage type");
        assertRejected(caseDir(tempDir, 1), """
                schema-version: 1
                id: nexus:test
                resistances:
                  'true': 0.5
                """, "resistances.true", "TRUE damage cannot have a resistance");
        assertRejected(caseDir(tempDir, 2), """
                schema-version: 1
                id: nexus:test
                resistances:
                  true: 0.5
                """, "resistances", "field names must be strings");
        assertRejected(caseDir(tempDir, 3), """
                schema-version: 1
                id: nexus:test
                limits:
                  type-caps:
                    void: 5
                """, "limits.type-caps.void", "unsupported damage type");
        assertRejected(caseDir(tempDir, 4), """
                schema-version: 1
                id: nexus:test
                resistances:
                  example:void: 0.2
                """, "resistances.example:void", "unsupported damage type");
    }

    @Test
    void acceptsRegisteredCustomDamageTypesInResistancesAndCaps() throws IOException {
        DamageType custom = new DamageType("example:void");
        Set<DamageType> supported = builtInTypes();
        supported.add(custom);
        Path dir = tempDir.resolve("profiles");
        write(dir, "custom.yml", """
                schema-version: 1
                id: nexus:voidward
                armor: 5.0
                resistances:
                  example:void: 0.25
                limits:
                  max-damage: 500.0
                  type-caps:
                    example:void: 100.0
                    'true': 200.0
                """);
        write(dir, "normalized.yml", """
                schema-version: 1
                id: nexus:normalized
                limits:
                  max-damage: 500.0
                  type-minimums:
                    Fire: 10.0
                    " ice ": 15.0
                    'True': 20.0
                    Example:Void: 30.0
                  type-caps:
                    FIRE: 100.0
                    'TRUE': 200.0
                    EXAMPLE:VOID: 150.0
                """);
        ProfileLoadOutcome outcome = new CombatProfileLoader(CombatLimits.defaults())
                .loadDirectory(dir, supported);
        assertTrue(outcome.success(), () -> "errors: " + outcome.errors());
        DamageProfile profile = outcome.profiles().get("nexus:voidward");
        assertEquals(0.25, profile.resistance(custom));
        assertEquals(100.0, profile.limits().capFor(custom));
        assertEquals(200.0, profile.limits().capFor(DamageType.TRUE));
        assertEquals(500.0, profile.limits().capFor(DamageType.FIRE));
        DamageProfile normalized = outcome.profiles().get("nexus:normalized");
        assertEquals(10.0, normalized.limits().minimumFor(DamageType.FIRE));
        assertEquals(100.0, normalized.limits().capFor(DamageType.FIRE));
        assertEquals(15.0, normalized.limits().minimumFor(DamageType.ICE));
        assertEquals(20.0, normalized.limits().minimumFor(DamageType.TRUE));
        assertEquals(200.0, normalized.limits().capFor(DamageType.TRUE));
        assertEquals(30.0, normalized.limits().minimumFor(custom));
        assertEquals(150.0, normalized.limits().capFor(custom));
    }

    @Test
    void rejectsDuplicateProfileIdsAcrossFiles() throws IOException {
        Path dir = tempDir.resolve("profiles");
        write(dir, "one.yml", """
                schema-version: 1
                id: nexus:same
                armor: 1
                """);
        write(dir, "two.yml", """
                schema-version: 1
                id: nexus:same
                armor: 2
                """);
        ProfileLoadOutcome outcome = new CombatProfileLoader(CombatLimits.defaults())
                .loadDirectory(dir, builtInTypes());
        assertFalse(outcome.success());
        String joined = String.join("\n", outcome.errors());
        assertTrue(joined.contains("two.yml: id: duplicate profile ID 'nexus:same'"), joined);
        assertTrue(joined.contains("one.yml"), joined);
    }

    @Test
    void enforcesFileCountAndTotalProfileLimits() throws IOException {
        Path tooManyFiles = tempDir.resolve("many-files");
        write(tooManyFiles, "one.yml", "schema-version: 1\nid: nexus:one\n");
        write(tooManyFiles, "two.yml", "schema-version: 1\nid: nexus:two\n");
        write(tooManyFiles, "three.yml", "schema-version: 1\nid: nexus:three\n");
        ProfileLoadOutcome fileLimit = new CombatProfileLoader(
                limits(64, 2, 64 * 1024, 64 * 1024, 20))
                .loadDirectory(tooManyFiles, builtInTypes());
        assertFalse(fileLimit.success());
        assertTrue(String.join("\n", fileLimit.errors()).contains("maximum is 2"));

        Path tooManyProfiles = tempDir.resolve("many-profiles");
        write(tooManyProfiles, "one.yml", "schema-version: 1\nid: nexus:one\n");
        write(tooManyProfiles, "two.yml", "schema-version: 1\nid: nexus:two\n");
        ProfileLoadOutcome profileLimit = new CombatProfileLoader(
                limits(2, 64, 64 * 1024, 64 * 1024, 20))
                .loadDirectory(tooManyProfiles, builtInTypes());
        assertFalse(profileLimit.success());
        assertTrue(String.join("\n", profileLimit.errors())
                .contains("maximum is 2 including built-in nexus:default"));
    }

    @Test
    void enforcesFileSizeCodePointAndAliasLimits() throws IOException {
        Path bytesDir = tempDir.resolve("bytes");
        write(bytesDir, "profile.yml", VALID_PROFILE);
        ProfileLoadOutcome bytesOutcome = new CombatProfileLoader(
                limits(64, 64, 16, 64 * 1024, 20))
                .loadDirectory(bytesDir, builtInTypes());
        assertFalse(bytesOutcome.success());
        assertTrue(String.join("\n", bytesOutcome.errors())
                .contains("input exceeds the limit of 16 bytes"));

        Path codePointDir = tempDir.resolve("code-points");
        write(codePointDir, "profile.yml", VALID_PROFILE);
        ProfileLoadOutcome codePointOutcome = new CombatProfileLoader(
                limits(64, 64, 64 * 1024, 10, 20))
                .loadDirectory(codePointDir, builtInTypes());
        assertFalse(codePointOutcome.success());
        assertTrue(String.join("\n", codePointOutcome.errors()).contains("10 code points"));

        Path aliasDir = tempDir.resolve("aliases");
        write(aliasDir, "profile.yml", """
                schema-version: 1
                id: nexus:aliased
                armor: 0.0
                extra: &base
                  nested: 1
                copy-one: *base
                copy-two: *base
                copy-three: *base
                """);
        ProfileLoadOutcome aliasOutcome = new CombatProfileLoader(
                limits(64, 64, 64 * 1024, 64 * 1024, 2))
                .loadDirectory(aliasDir, builtInTypes());
        assertFalse(aliasOutcome.success(), "aliases over the configured limit must be rejected");
        assertTrue(String.join("\n", aliasOutcome.errors()).toLowerCase().contains("alias"),
                String.join("\n", aliasOutcome.errors()));
    }

    @Test
    void boundsReportedErrorsForUntrustedInput() throws IOException {
        StringBuilder yaml = new StringBuilder("schema-version: 1\nid: nexus:many-errors\n");
        for (int index = 0; index < 80; index++) {
            yaml.append("unknown-field-").append(index).append(": 1\n");
        }
        Path dir = tempDir.resolve("errors");
        write(dir, "profile.yml", yaml.toString());
        ProfileLoadOutcome outcome = new CombatProfileLoader(CombatLimits.defaults())
                .loadDirectory(dir, builtInTypes());
        assertFalse(outcome.success());
        assertTrue(outcome.errors().size() <= CombatProfileLoader.MAX_REPORTED_ERRORS + 1);
        String joined = String.join("\n", outcome.errors());
        assertTrue(joined.contains("additional errors omitted"), joined);
    }

    @Test
    void parsesCriticalConfigurationAndDefaultsToDisabled() throws IOException {
        Path dir = tempDir.resolve("critical-profiles");
        write(dir, "crit.yml", """
                schema-version: 1
                id: nexus:crit
                critical:
                  enabled: true
                  chance: 0.25
                  multiplier: 2.5
                """);
        write(dir, "disabled.yml", """
                schema-version: 1
                id: nexus:no-crit
                critical:
                  enabled: false
                  chance: 0.5
                  multiplier: 3.0
                """);
        write(dir, "minimal.yml", """
                schema-version: 1
                id: nexus:minimal
                """);
        ProfileLoadOutcome outcome = new CombatProfileLoader(CombatLimits.defaults())
                .loadDirectory(dir, builtInTypes());
        assertTrue(outcome.success(), () -> "errors: " + outcome.errors());
        assertEquals(DamageProfile.DEFAULT.critical(), outcome.profiles()
                .get(DamageProfile.DEFAULT_ID).critical());
        var crit = outcome.profiles().get("nexus:crit").critical();
        assertTrue(crit.enabled());
        assertEquals(0.25, crit.chance());
        assertEquals(2.5, crit.multiplier());
        var disabled = outcome.profiles().get("nexus:no-crit").critical();
        assertFalse(disabled.enabled());
        assertEquals(0.5, disabled.chance());
        assertEquals(3.0, disabled.multiplier());
        var minimal = outcome.profiles().get("nexus:minimal").critical();
        assertFalse(minimal.enabled());
        assertEquals(0.0, minimal.chance());
        assertEquals(1.0, minimal.multiplier());
    }

    @Test
    void rejectsInvalidCriticalConfiguration() throws IOException {
        assertRejected(caseDir(tempDir, 0), """
                schema-version: 1
                id: nexus:test
                critical: true
                """, "critical", "must be a mapping");
        assertRejected(caseDir(tempDir, 1), """
                schema-version: 1
                id: nexus:test
                critical:
                  chance: 0.5
                """, "critical.enabled", "required field is missing");
        assertRejected(caseDir(tempDir, 2), """
                schema-version: 1
                id: nexus:test
                critical:
                  enabled: 'true'
                """, "critical.enabled", "must be a boolean");
        assertRejected(caseDir(tempDir, 3), """
                schema-version: 1
                id: nexus:test
                critical:
                  enabled: 1
                """, "critical.enabled", "must be a boolean");
        assertRejected(caseDir(tempDir, 4), """
                schema-version: 1
                id: nexus:test
                critical:
                  enabled: true
                  luck: 1
                """, "critical.luck", "unknown field");
        assertRejected(caseDir(tempDir, 5), """
                schema-version: 1
                id: nexus:test
                critical:
                  enabled: true
                  chance: high
                """, "critical.chance", "must be a number");
        assertRejected(caseDir(tempDir, 6), """
                schema-version: 1
                id: nexus:test
                critical:
                  enabled: true
                  chance: .nan
                """, "critical.chance", "must be finite");
        assertRejected(caseDir(tempDir, 7), """
                schema-version: 1
                id: nexus:test
                critical:
                  enabled: true
                  chance: -0.1
                """, "critical.chance", "between 0.0 and 1.0");
        assertRejected(caseDir(tempDir, 8), """
                schema-version: 1
                id: nexus:test
                critical:
                  enabled: true
                  chance: 1.1
                """, "critical.chance", "between 0.0 and 1.0");
        assertRejected(caseDir(tempDir, 9), """
                schema-version: 1
                id: nexus:test
                critical:
                  enabled: true
                  chance: 0.5
                  multiplier: high
                """, "critical.multiplier", "must be a number");
        assertRejected(caseDir(tempDir, 10), """
                schema-version: 1
                id: nexus:test
                critical:
                  enabled: true
                  chance: 0.5
                  multiplier: .inf
                """, "critical.multiplier", "must be finite");
        assertRejected(caseDir(tempDir, 11), """
                schema-version: 1
                id: nexus:test
                critical:
                  enabled: true
                  chance: 0.5
                  multiplier: 0.99
                """, "critical.multiplier", "between 1.0 and 10.0");
        assertRejected(caseDir(tempDir, 12), """
                schema-version: 1
                id: nexus:test
                critical:
                  enabled: true
                  chance: 0.5
                  multiplier: 10.1
                """, "critical.multiplier", "between 1.0 and 10.0");
        assertRejected(caseDir(tempDir, 13), """
                schema-version: 1
                id: nexus:test
                critical:
                  enabled: true
                  chance: 0.5
                  chance: 0.6
                """, "invalid YAML");
        assertRejected(caseDir(tempDir, 14), """
                schema-version: 1
                id: nexus:test
                critical:
                  enabled: false
                  multiplier: -1.0
                """, "critical.multiplier", "between 1.0 and 10.0");
    }

    @Test
    void ignoresNonYmlFilesAndRejectsScriptLikeTags() throws IOException {
        Path dir = tempDir.resolve("profiles");
        write(dir, "profile.yml", VALID_PROFILE);
        write(dir, "notes.txt", "schema-version: 1\nthis is: [not, loaded");
        write(dir, "nested/other.yml", "schema-version: 1\nid: nexus:nested\n");
        ProfileLoadOutcome outcome = new CombatProfileLoader(CombatLimits.defaults())
                .loadDirectory(dir, builtInTypes());
        assertTrue(outcome.success(), () -> "errors: " + outcome.errors());
        assertEquals(2, outcome.profiles().size());

        Path tagDir = tempDir.resolve("tags");
        write(tagDir, "profile.yml", """
                schema-version: 1
                id: nexus:tagged
                armor: !!java.net.URL ["http://127.0.0.1/"]
                """);
        ProfileLoadOutcome tagOutcome = new CombatProfileLoader(CombatLimits.defaults())
                .loadDirectory(tagDir, builtInTypes());
        assertFalse(tagOutcome.success());
        List<String> errors = new ArrayList<>(tagOutcome.errors());
        assertFalse(errors.isEmpty());
        assertFalse(errors.stream().anyMatch(error -> error.contains("Exception in thread")));
    }
}
