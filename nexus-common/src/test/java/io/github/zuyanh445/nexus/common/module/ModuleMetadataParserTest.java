package io.github.zuyanh445.nexus.common.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ModuleMetadataParserTest {

    private static final String VALID = """
            schema-version: 1
            id: nexus-skills
            version: 0.1.0
            nexus-api: '>=0.1.0 <0.2.0'
            requires:
              - nexus-core
            optional:
              - nexus-combat
            """;

    @Test
    void parsesValidMetadata() {
        ModuleMetadata metadata = ModuleMetadataParser.parse(VALID);
        assertEquals(1, metadata.schemaVersion());
        assertEquals("nexus-skills", metadata.id());
        assertEquals("0.1.0", metadata.version().toString());
        assertTrue(metadata.nexusApi().matches(io.github.zuyanh445.nexus.common.version.SemanticVersion.parse("0.1.0")));
        assertEquals(List.of("nexus-core"), metadata.requires());
        assertEquals(List.of("nexus-combat"), metadata.optional());
    }

    @Test
    void defaultsDependencyListsToEmpty() {
        ModuleMetadata metadata = ModuleMetadataParser.parse("""
                schema-version: 1
                id: nexus-core
                version: 0.1.0-SNAPSHOT
                nexus-api: '>=0.1.0 <0.2.0'
                """);
        assertEquals(List.of(), metadata.requires());
        assertEquals(List.of(), metadata.optional());
    }

    @Test
    void acceptsModuleIdBoundaryLengths() {
        String maxId = "a" + "b".repeat(63);
        assertEquals(64, maxId.length());
        ModuleMetadata metadata = ModuleMetadataParser.parse(metadataWithId(maxId));
        assertEquals(maxId, metadata.id());
        assertThrows(ModuleFormatException.class,
                () -> ModuleMetadataParser.parse(metadataWithId(maxId + "c")));
    }

    @Test
    void rejectsInvalidIds() {
        List<String> invalid = List.of("Nexus", "1abc", "-abc", "a_b", "a b", "");
        for (String id : invalid) {
            assertThrows(ModuleFormatException.class,
                    () -> ModuleMetadataParser.parse(metadataWithId(id)), id);
        }
    }

    @Test
    void rejectsInvalidSchemaVersion() {
        assertThrows(ModuleFormatException.class, () -> ModuleMetadataParser.parse("""
                schema-version: 2
                id: nexus-core
                version: 0.1.0
                nexus-api: '>=0.1.0 <0.2.0'
                """));
        assertThrows(ModuleFormatException.class, () -> ModuleMetadataParser.parse("""
                schema-version: '1'
                id: nexus-core
                version: 0.1.0
                nexus-api: '>=0.1.0 <0.2.0'
                """));
        assertThrows(ModuleFormatException.class, () -> ModuleMetadataParser.parse("""
                id: nexus-core
                version: 0.1.0
                nexus-api: '>=0.1.0 <0.2.0'
                """));
    }

    @Test
    void rejectsUnknownFieldsAndWrongTypes() {
        assertThrows(ModuleFormatException.class, () -> ModuleMetadataParser.parse("""
                schema-version: 1
                id: nexus-core
                version: 0.1.0
                nexus-api: '>=0.1.0 <0.2.0'
                extra: true
                """));
        assertThrows(ModuleFormatException.class, () -> ModuleMetadataParser.parse("""
                schema-version: 1
                id: nexus-core
                version: 1
                nexus-api: '>=0.1.0 <0.2.0'
                """));
        assertThrows(ModuleFormatException.class, () -> ModuleMetadataParser.parse("""
                schema-version: 1
                id: nexus-core
                version: 0.1.0
                nexus-api: '>=0.1.0 <0.2.0'
                requires: nexus-core
                """));
        assertThrows(ModuleFormatException.class, () -> ModuleMetadataParser.parse("""
                schema-version: 1
                id: nexus-core
                version: 0.1.0
                nexus-api: '>=0.1.0 <0.2.0'
                requires:
                  - 7
                """));
    }

    @Test
    void rejectsInvalidVersionRangeAndDependencies() {
        assertThrows(ModuleFormatException.class, () -> ModuleMetadataParser.parse("""
                schema-version: 1
                id: nexus-core
                version: not-a-version
                nexus-api: '>=0.1.0 <0.2.0'
                """));
        assertThrows(ModuleFormatException.class, () -> ModuleMetadataParser.parse("""
                schema-version: 1
                id: nexus-core
                version: 0.1.0
                nexus-api: '^0.1.0'
                """));
        assertThrows(ModuleFormatException.class, () -> ModuleMetadataParser.parse("""
                schema-version: 1
                id: nexus-core
                version: 0.1.0
                nexus-api: '>=0.1.0 <0.2.0'
                requires:
                  - nexus-core
                """));
        assertThrows(ModuleFormatException.class, () -> ModuleMetadataParser.parse("""
                schema-version: 1
                id: nexus-core
                version: 0.1.0
                nexus-api: '>=0.1.0 <0.2.0'
                requires:
                  - nexus-skills
                  - nexus-skills
                """));
        assertThrows(ModuleFormatException.class, () -> ModuleMetadataParser.parse("""
                schema-version: 1
                id: nexus-core
                version: 0.1.0
                nexus-api: '>=0.1.0 <0.2.0'
                requires:
                  - nexus-skills
                optional:
                  - nexus-skills
                """));
    }

    @Test
    void rejectsDuplicateKeysAndNonMappingRoot() {
        assertThrows(ModuleFormatException.class, () -> ModuleMetadataParser.parse("""
                schema-version: 1
                schema-version: 1
                id: nexus-core
                version: 0.1.0
                nexus-api: '>=0.1.0 <0.2.0'
                """));
        assertThrows(ModuleFormatException.class, () -> ModuleMetadataParser.parse("- not\n- a\n- map\n"));
    }

    private static String metadataWithId(String id) {
        return """
                schema-version: 1
                id: %s
                version: 0.1.0
                nexus-api: '>=0.1.0 <0.2.0'
                """.formatted(id);
    }
}
