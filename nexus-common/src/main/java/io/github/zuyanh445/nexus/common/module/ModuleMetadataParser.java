package io.github.zuyanh445.nexus.common.module;

import io.github.zuyanh445.nexus.common.version.SemanticVersion;
import io.github.zuyanh445.nexus.common.version.VersionRange;
import io.github.zuyanh445.nexus.common.yaml.YamlFormatException;
import io.github.zuyanh445.nexus.common.yaml.YamlSupport;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Strict parser for {@code nexus-module.yml}.
 *
 * <p>Schema version 1 fields: {@code schema-version}, {@code id},
 * {@code version}, {@code nexus-api}, {@code requires} and {@code optional}.
 * Unknown fields, duplicate YAML keys, wrong types and invalid IDs are
 * rejected. This class is stateless and independent of Paper.</p>
 */
public final class ModuleMetadataParser {

    public static final int SUPPORTED_SCHEMA_VERSION = 1;
    public static final int MAX_CODE_POINTS = 64 * 1024;
    public static final int MAX_ALIASES = 20;
    public static final Pattern ID_PATTERN = Pattern.compile("[a-z][a-z0-9-]{0,63}");

    private static final Set<String> ALLOWED_FIELDS = Set.of(
            "schema-version", "id", "version", "nexus-api", "requires", "optional");

    private ModuleMetadataParser() {
    }

    /**
     * Parses and validates module metadata.
     *
     * @param yaml YAML source
     * @return validated immutable metadata
     * @throws ModuleFormatException if parsing or validation fails
     */
    public static ModuleMetadata parse(String yaml) {
        Object root;
        try {
            root = YamlSupport.loadSingleDocument("nexus-module.yml", yaml, MAX_CODE_POINTS, MAX_ALIASES);
        } catch (YamlFormatException error) {
            throw new ModuleFormatException(error.getMessage(), error);
        }
        if (!(root instanceof Map<?, ?> map)) {
            throw new ModuleFormatException("nexus-module.yml must contain a YAML mapping");
        }
        for (Object key : map.keySet()) {
            if (!(key instanceof String stringKey)) {
                throw new ModuleFormatException("Module metadata keys must be strings");
            }
            if (!ALLOWED_FIELDS.contains(stringKey)) {
                throw new ModuleFormatException("Unknown module metadata field: '" + stringKey + "'");
            }
        }

        int schemaVersion = requireInteger(map, "schema-version");
        if (schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            throw new ModuleFormatException(
                    "Unsupported module schema-version: " + schemaVersion
                            + " (supported: " + SUPPORTED_SCHEMA_VERSION + ")");
        }

        String id = requireString(map, "id");
        validateId(id, "id");

        String versionText = requireString(map, "version");
        SemanticVersion version;
        try {
            version = SemanticVersion.parse(versionText);
        } catch (IllegalArgumentException error) {
            throw new ModuleFormatException("Invalid version: " + error.getMessage(), error);
        }

        String nexusApiText = requireString(map, "nexus-api");
        VersionRange nexusApi;
        try {
            nexusApi = VersionRange.parse(nexusApiText);
        } catch (IllegalArgumentException error) {
            throw new ModuleFormatException("Invalid nexus-api range: " + error.getMessage(), error);
        }

        List<String> requires = parseIdList(map, "requires", id);
        List<String> optional = parseIdList(map, "optional", id);
        Set<String> requiredIds = new HashSet<>(requires);
        for (String optionalId : optional) {
            if (requiredIds.contains(optionalId)) {
                throw new ModuleFormatException(
                        "Module '" + id + "' lists '" + optionalId + "' as both required and optional");
            }
        }

        return new ModuleMetadata(schemaVersion, id, version, nexusApi, requires, optional);
    }

    private static int requireInteger(Map<?, ?> map, String field) {
        if (!map.containsKey(field)) {
            throw new ModuleFormatException("Missing required module metadata field: '" + field + "'");
        }
        Object value = map.get(field);
        if (!(value instanceof Integer integer)) {
            throw new ModuleFormatException("Field '" + field + "' must be an integer");
        }
        return integer;
    }

    private static String requireString(Map<?, ?> map, String field) {
        if (!map.containsKey(field)) {
            throw new ModuleFormatException("Missing required module metadata field: '" + field + "'");
        }
        Object value = map.get(field);
        if (!(value instanceof String string)) {
            throw new ModuleFormatException("Field '" + field + "' must be a string");
        }
        return string;
    }

    private static List<String> parseIdList(Map<?, ?> map, String field, String ownerId) {
        if (!map.containsKey(field)) {
            return List.of();
        }
        Object value = map.get(field);
        if (!(value instanceof List<?> list)) {
            throw new ModuleFormatException("Field '" + field + "' must be a list of module IDs");
        }
        List<String> ids = new ArrayList<>(list.size());
        Set<String> seen = new HashSet<>();
        for (int index = 0; index < list.size(); index++) {
            Object item = list.get(index);
            if (!(item instanceof String id)) {
                throw new ModuleFormatException("Field '" + field + "[" + index + "]' must be a string module ID");
            }
            validateId(id, field + "[" + index + "]");
            if (id.equals(ownerId)) {
                throw new ModuleFormatException("Module '" + ownerId + "' must not depend on itself");
            }
            if (!seen.add(id)) {
                throw new ModuleFormatException("Duplicate module ID '" + id + "' in '" + field + "'");
            }
            ids.add(id);
        }
        return ids;
    }

    private static void validateId(String id, String field) {
        if (!ID_PATTERN.matcher(id).matches()) {
            throw new ModuleFormatException(
                    "Invalid module ID in '" + field + "': '" + id + "' (must match " + ID_PATTERN.pattern() + ")");
        }
    }
}
