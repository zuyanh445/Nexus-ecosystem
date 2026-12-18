package io.github.zuyanh445.nexus.common.version;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class VersionRangeTest {

    @Test
    void matchesAndRange() {
        VersionRange range = VersionRange.parse(">=0.1.0 <0.2.0");
        assertTrue(range.matches(SemanticVersion.parse("0.1.0")));
        assertTrue(range.matches(SemanticVersion.parse("0.1.9")));
        assertTrue(range.matches(SemanticVersion.parse("0.1.1-SNAPSHOT")));
        assertFalse(range.matches(SemanticVersion.parse("0.1.0-SNAPSHOT")));
        assertFalse(range.matches(SemanticVersion.parse("0.0.9")));
        assertFalse(range.matches(SemanticVersion.parse("0.2.0")));
        assertEquals(">=0.1.0 <0.2.0", range.toString());
    }

    @Test
    void supportsExactAndMixedComparators() {
        VersionRange exact = VersionRange.parse("0.1.0");
        assertTrue(exact.matches(SemanticVersion.parse("0.1.0")));
        assertFalse(exact.matches(SemanticVersion.parse("0.1.1")));
        assertEquals("0.1.0", exact.toString());

        VersionRange mixed = VersionRange.parse(">0.1.0 <=0.2.0");
        assertFalse(mixed.matches(SemanticVersion.parse("0.1.0")));
        assertTrue(mixed.matches(SemanticVersion.parse("0.1.1")));
        assertTrue(mixed.matches(SemanticVersion.parse("0.2.0")));
        assertFalse(mixed.matches(SemanticVersion.parse("0.2.1")));
    }

    @Test
    void rejectsUnsupportedRangeSyntax() {
        List<String> invalid = List.of(
                "",
                "   ",
                ">=0.1.0 || <0.2.0",
                "^0.1.0",
                "~0.1.0",
                ">=0.1.0,<0.2.0",
                ">=",
                ">=0.1.0 garbage",
                ">=0.1");
        for (String value : invalid) {
            assertThrows(IllegalArgumentException.class, () -> VersionRange.parse(value), value);
        }
    }
}
