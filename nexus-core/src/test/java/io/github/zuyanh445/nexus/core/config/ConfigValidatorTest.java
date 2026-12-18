package io.github.zuyanh445.nexus.core.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ConfigValidatorTest {

    private static final String VALID = """
            storage:
              type: sqlite
              sqlite:
                file: data/nexus.db
            diagnostics:
              debug: false
            """;

    @Test
    void parsesDefaultConfiguration() {
        CoreConfig config = ConfigValidator.parse(VALID);
        assertEquals("sqlite", config.storage().type());
        assertEquals("data/nexus.db", config.sqliteFile());
        assertFalse(config.diagnostics().debug());
    }

    @Test
    void normalizesBackslashPathSeparators() {
        String yaml = VALID.replace("data/nexus.db", "'data\\nexus.db'");
        CoreConfig config = ConfigValidator.parse(yaml);
        assertEquals("data/nexus.db", config.sqliteFile());
    }

    @Test
    void rejectsUnknownFieldsAndMissingSections() {
        assertInvalid(VALID + "extra: true\n", "extra: unknown field");
        assertInvalid(VALID.replace("diagnostics:\n  debug: false\n", ""), "diagnostics: required field is missing");
        assertInvalid(VALID.replace("  sqlite:\n    file: data/nexus.db\n", ""), "storage.sqlite: required field is missing");
        assertInvalid(VALID.replace("  debug: false\n", "  other: true\n"), "diagnostics.debug: required field is missing");
        assertInvalid(VALID.replace("  sqlite:\n", "  extra: true\n  sqlite:\n"), "storage.extra: unknown field");
        assertInvalid(VALID.replace("    file: data/nexus.db\n", "    file: data/nexus.db\n    extra: true\n"),
                "storage.sqlite.extra: unknown field");
    }

    @Test
    void rejectsWrongTypesAndUnsupportedStorage() {
        assertInvalid(VALID.replace("type: sqlite", "type: mysql"), "only 'sqlite' is supported");
        assertInvalid(VALID.replace("type: sqlite", "type: 7"), "storage.type: must be a string");
        assertInvalid(VALID.replace("file: data/nexus.db", "file: 7"), "storage.sqlite.file: must be a string");
        assertInvalid(VALID.replace("debug: false", "debug: 'false'"), "diagnostics.debug: must be a boolean");
        assertInvalid("storage: sqlite\ndiagnostics:\n  debug: false\n", "storage: must be a mapping");
        assertInvalid("- not\n- a\n- mapping\n", "config root must be a YAML mapping");
    }

    @Test
    void rejectsUnsafeSqlitePaths() {
        for (String path : new String[] {
                "/tmp/nexus.db",
                "C:/nexus.db",
                "C:\\\\nexus.db",
                "\\\\\\\\server\\\\share\\\\nexus.db",
                "../nexus.db",
                "data/../nexus.db",
                "data//nexus.db",
                "./nexus.db",
                "data/a:b.db",
                "''",
                "'   '"
        }) {
            assertInvalid(VALID.replace("data/nexus.db", path), "storage.sqlite.file");
        }
    }

    @Test
    void rejectsMalformedDuplicateAndOversizedYaml() {
        assertThrows(ConfigValidationException.class, () -> ConfigValidator.parse("storage: [unclosed"));
        assertThrows(ConfigValidationException.class, () -> ConfigValidator.parse(VALID + "diagnostics:\n  debug: true\n"));
        assertThrows(ConfigValidationException.class, () -> ConfigValidator.parse(VALID + "---\n" + VALID));
        assertThrows(ConfigValidationException.class,
                () -> ConfigValidator.parse("x".repeat(ConfigValidator.MAX_CODE_POINTS + 1)));
    }

    private static void assertInvalid(String yaml, String expectedFragment) {
        ConfigValidationException error = assertThrows(ConfigValidationException.class, () -> ConfigValidator.parse(yaml));
        assertTrue(error.errors().stream().anyMatch(message -> message.contains(expectedFragment)),
                () -> "Expected fragment '" + expectedFragment + "' in " + error.errors());
    }
}
