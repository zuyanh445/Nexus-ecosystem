package io.github.zuyanh445.nexus.core.config;

import io.github.zuyanh445.nexus.common.yaml.YamlFormatException;
import io.github.zuyanh445.nexus.common.yaml.YamlSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Strict parser and validator for {@code config.yml}.
 *
 * <p>No Bukkit or Paper API is used. The returned configuration is immutable
 * and can be published atomically across threads. Unknown keys, wrong types,
 * unsupported storage types and unsafe file paths are rejected.</p>
 */
public final class ConfigValidator {

    public static final int MAX_CODE_POINTS = 64 * 1024;
    public static final int MAX_ALIASES = 20;

    private static final Set<String> ROOT_FIELDS = Set.of("storage", "diagnostics");
    private static final Set<String> STORAGE_FIELDS = Set.of("type", "sqlite");
    private static final Set<String> SQLITE_FIELDS = Set.of("file");
    private static final Set<String> DIAGNOSTICS_FIELDS = Set.of("debug");
    private static final Pattern WINDOWS_DRIVE = Pattern.compile("^[A-Za-z]:.*");

    private ConfigValidator() {
    }

    /**
     * Parses and validates configuration YAML.
     *
     * @throws ConfigValidationException if YAML syntax or configuration values are invalid
     */
    public static CoreConfig parse(String yaml) {
        Object root;
        try {
            root = YamlSupport.loadSingleDocument("config.yml", yaml, MAX_CODE_POINTS, MAX_ALIASES);
        } catch (YamlFormatException error) {
            throw new ConfigValidationException(List.of(error.getMessage()));
        }
        return validate(root);
    }

    /** Validates an already parsed YAML root value. */
    public static CoreConfig validate(Object root) {
        List<String> errors = new ArrayList<>();
        if (!(root instanceof Map<?, ?> map)) {
            errors.add("config root must be a YAML mapping");
            throw new ConfigValidationException(errors);
        }
        checkStringKeys(map, "config", errors);
        checkAllowedFields(map, ROOT_FIELDS, "", errors);

        Map<?, ?> storage = requireMap(map, "storage", "storage", errors);
        Map<?, ?> diagnostics = requireMap(map, "diagnostics", "diagnostics", errors);

        CoreConfig.Storage storageValue = null;
        if (storage != null) {
            checkStringKeys(storage, "storage", errors);
            checkAllowedFields(storage, STORAGE_FIELDS, "storage.", errors);
            String type = requireString(storage, "type", "storage.type", errors);
            if (type != null && !CoreConfig.SQLITE_TYPE.equals(type)) {
                errors.add("storage.type: only '" + CoreConfig.SQLITE_TYPE + "' is supported in M0");
            }
            Map<?, ?> sqlite = requireMap(storage, "sqlite", "storage.sqlite", errors);
            CoreConfig.Sqlite sqliteValue = null;
            if (sqlite != null) {
                checkStringKeys(sqlite, "storage.sqlite", errors);
                checkAllowedFields(sqlite, SQLITE_FIELDS, "storage.sqlite.", errors);
                String file = requireString(sqlite, "file", "storage.sqlite.file", errors);
                if (file != null) {
                    String safeFile = validateRelativePath(file, "storage.sqlite.file", errors);
                    if (safeFile != null) {
                        sqliteValue = new CoreConfig.Sqlite(safeFile);
                    }
                }
            }
            if (type != null && sqliteValue != null) {
                storageValue = new CoreConfig.Storage(type, sqliteValue);
            }
        }

        CoreConfig.Diagnostics diagnosticsValue = null;
        if (diagnostics != null) {
            checkStringKeys(diagnostics, "diagnostics", errors);
            checkAllowedFields(diagnostics, DIAGNOSTICS_FIELDS, "diagnostics.", errors);
            Boolean debug = requireBoolean(diagnostics, "debug", "diagnostics.debug", errors);
            if (debug != null) {
                diagnosticsValue = new CoreConfig.Diagnostics(debug);
            }
        }

        if (storageValue == null && errors.isEmpty()) {
            errors.add("storage: missing or invalid storage configuration");
        }
        if (diagnosticsValue == null && errors.isEmpty()) {
            errors.add("diagnostics: missing or invalid diagnostics configuration");
        }
        if (!errors.isEmpty()) {
            throw new ConfigValidationException(errors);
        }
        return new CoreConfig(storageValue, diagnosticsValue);
    }

    private static void checkStringKeys(Map<?, ?> map, String path, List<String> errors) {
        for (Object key : map.keySet()) {
            if (!(key instanceof String)) {
                errors.add(path + ": keys must be strings");
            }
        }
    }

    private static void checkAllowedFields(Map<?, ?> map, Set<String> allowed, String prefix, List<String> errors) {
        for (Object key : map.keySet()) {
            if (key instanceof String stringKey && !allowed.contains(stringKey)) {
                errors.add(prefix + stringKey + ": unknown field");
            }
        }
    }

    private static Map<?, ?> requireMap(Map<?, ?> parent, String field, String path, List<String> errors) {
        if (!parent.containsKey(field)) {
            errors.add(path + ": required field is missing");
            return null;
        }
        Object value = parent.get(field);
        if (!(value instanceof Map<?, ?> map)) {
            errors.add(path + ": must be a mapping");
            return null;
        }
        return map;
    }

    private static String requireString(Map<?, ?> parent, String field, String path, List<String> errors) {
        if (!parent.containsKey(field)) {
            errors.add(path + ": required field is missing");
            return null;
        }
        Object value = parent.get(field);
        if (!(value instanceof String text)) {
            errors.add(path + ": must be a string");
            return null;
        }
        return text;
    }

    private static Boolean requireBoolean(Map<?, ?> parent, String field, String path, List<String> errors) {
        if (!parent.containsKey(field)) {
            errors.add(path + ": required field is missing");
            return null;
        }
        Object value = parent.get(field);
        if (!(value instanceof Boolean bool)) {
            errors.add(path + ": must be a boolean");
            return null;
        }
        return bool;
    }

    private static String validateRelativePath(String value, String path, List<String> errors) {
        if (value.isBlank()) {
            errors.add(path + ": must not be blank");
            return null;
        }
        if (value.indexOf('\0') >= 0) {
            errors.add(path + ": must not contain NUL characters");
            return null;
        }
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character < 0x20 || character == 0x7f) {
                errors.add(path + ": must not contain control characters");
                return null;
            }
        }
        String normalized = value.replace('\\', '/');
        if (normalized.startsWith("/") || normalized.startsWith("//") || WINDOWS_DRIVE.matcher(normalized).matches()) {
            errors.add(path + ": must be a relative path inside the plugin data folder");
            return null;
        }
        if (normalized.indexOf(':') >= 0) {
            errors.add(path + ": must not contain ':'");
            return null;
        }
        String[] segments = normalized.split("/", -1);
        for (String segment : segments) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                errors.add(path + ": must not contain empty, '.' or '..' path segments");
                return null;
            }
        }
        return normalized;
    }
}
