package io.github.zuyanh445.nexus.common.version;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class SemanticVersionTest {

    @Test
    void parsesAndFormatsVersions() {
        SemanticVersion version = SemanticVersion.parse("1.2.3-alpha.1+build.7");
        assertEquals("1", version.major().toString());
        assertEquals("2", version.minor().toString());
        assertEquals("3", version.patch().toString());
        assertEquals("alpha.1", version.preRelease());
        assertEquals("build.7", version.build());
        assertEquals("1.2.3-alpha.1+build.7", version.toString());
        assertEquals("0.1.0-SNAPSHOT", SemanticVersion.parse("0.1.0-SNAPSHOT").toString());
    }

    @Test
    void followsSemverPrecedenceOrder() {
        List<String> ordered = List.of(
                "1.0.0-alpha",
                "1.0.0-alpha.1",
                "1.0.0-alpha.beta",
                "1.0.0-beta",
                "1.0.0-beta.2",
                "1.0.0-beta.11",
                "1.0.0-rc.1",
                "1.0.0",
                "1.0.1",
                "1.1.0",
                "2.0.0");
        for (int index = 0; index < ordered.size() - 1; index++) {
            SemanticVersion left = SemanticVersion.parse(ordered.get(index));
            SemanticVersion right = SemanticVersion.parse(ordered.get(index + 1));
            assertTrue(left.compareTo(right) < 0, left + " should be lower than " + right);
            assertTrue(right.compareTo(left) > 0, right + " should be higher than " + left);
        }
    }

    @Test
    void buildMetadataDoesNotAffectPrecedence() {
        SemanticVersion plain = SemanticVersion.parse("1.0.0");
        SemanticVersion withBuild = SemanticVersion.parse("1.0.0+001");
        assertEquals(0, plain.compareTo(withBuild));
        assertFalse(plain.equals(withBuild));
        assertEquals("1.0.0+001", withBuild.toString());
    }

    @Test
    void rejectsInvalidVersions() {
        List<String> invalid = List.of(
                "",
                "1",
                "1.0",
                "01.0.0",
                "1.0.0-01",
                "1.0.0-",
                "1.0.0+",
                "v1.0.0",
                "1.0.0.0",
                "1.0.0-alpha..1");
        for (String value : invalid) {
            assertThrows(IllegalArgumentException.class, () -> SemanticVersion.parse(value), value);
        }
    }
}
