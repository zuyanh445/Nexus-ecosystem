package io.github.zuyanh445.nexus.common.yaml;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class YamlSupportTest {

    @Test
    void loadsPlainJavaValues() {
        Object value = YamlSupport.loadSingleDocument(
                "test", "a: 1\nb: [x, y]\nc: true\n", 1024, 5);
        Map<?, ?> map = assertInstanceOf(Map.class, value);
        assertEquals(1, map.get("a"));
        assertEquals(List.of("x", "y"), map.get("b"));
        assertEquals(Boolean.TRUE, map.get("c"));
    }

    @Test
    void rejectsDuplicateKeys() {
        assertThrows(YamlFormatException.class,
                () -> YamlSupport.loadSingleDocument("test", "a: 1\na: 2\n", 1024, 5));
    }

    @Test
    void rejectsMultipleDocumentsAndEmptyInput() {
        assertThrows(YamlFormatException.class,
                () -> YamlSupport.loadSingleDocument("test", "a: 1\n---\nb: 2\n", 1024, 5));
        assertThrows(YamlFormatException.class,
                () -> YamlSupport.loadSingleDocument("test", "", 1024, 5));
    }

    @Test
    void enforcesCodePointLimit() {
        assertThrows(YamlFormatException.class,
                () -> YamlSupport.loadSingleDocument("test", "a: 12345", 4, 5));
        assertThrows(YamlFormatException.class,
                () -> YamlSupport.loadSingleDocument("test", "éééé", 3, 5));
    }

    @Test
    void enforcesAliasLimit() {
        String yaml = "a: &x [1, 2]\nb: *x\n";
        assertThrows(YamlFormatException.class,
                () -> YamlSupport.loadSingleDocument("test", yaml, 1024, 0));
        Object value = YamlSupport.loadSingleDocument("test", yaml, 1024, 1);
        assertTrue(value instanceof Map<?, ?>);
    }

    @Test
    void rejectsArbitraryJavaTags() {
        assertThrows(YamlFormatException.class,
                () -> YamlSupport.loadSingleDocument("test", "a: !!java.lang.Runtime {}\n", 1024, 5));
    }
}
