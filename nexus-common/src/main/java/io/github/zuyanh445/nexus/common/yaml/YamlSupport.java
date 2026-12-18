package io.github.zuyanh445.nexus.common.yaml;

import java.util.Iterator;
import java.util.Objects;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;

/**
 * Safe, bounded YAML parsing into plain Java values.
 *
 * <p>SnakeYAML Engine does not construct JavaBeans or arbitrary types from
 * tags. It returns only maps, lists, strings, numbers, booleans and null.
 * Each call creates its own {@link Load}; callers may run this class on any
 * worker thread. This class is stateless.</p>
 */
public final class YamlSupport {

    private YamlSupport() {
    }

    /**
     * Parses exactly one YAML document.
     *
     * @param label short source label for error messages
     * @param content UTF-8 YAML text
     * @param maxCodePoints maximum input code points
     * @param maxAliases maximum aliases allowed for collections
     * @return parsed root value, which can be null for an explicit null document
     * @throws YamlFormatException if parsing fails, the input is empty,
     *     multiple documents exist or a limit is exceeded
     */
    public static Object loadSingleDocument(String label, String content, int maxCodePoints, int maxAliases) {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(content, "content");
        if (maxCodePoints <= 0) {
            throw new IllegalArgumentException("maxCodePoints must be positive");
        }
        if (maxAliases < 0) {
            throw new IllegalArgumentException("maxAliases must not be negative");
        }
        if (content.codePointCount(0, content.length()) > maxCodePoints) {
            throw new YamlFormatException(label + ": YAML exceeds the limit of " + maxCodePoints + " code points");
        }
        LoadSettings settings = LoadSettings.builder()
                .setLabel(label)
                .setAllowDuplicateKeys(false)
                .setCodePointLimit(maxCodePoints)
                .setMaxAliasesForCollections(maxAliases)
                .build();
        try {
            Iterator<Object> documents = new Load(settings).loadAllFromString(content).iterator();
            if (!documents.hasNext()) {
                throw new YamlFormatException(label + ": YAML document is empty");
            }
            Object first = documents.next();
            if (documents.hasNext()) {
                throw new YamlFormatException(label + ": multiple YAML documents are not allowed");
            }
            return first;
        } catch (YamlFormatException error) {
            throw error;
        } catch (RuntimeException error) {
            throw new YamlFormatException(label + ": invalid YAML: " + error.getMessage(), error);
        }
    }
}
