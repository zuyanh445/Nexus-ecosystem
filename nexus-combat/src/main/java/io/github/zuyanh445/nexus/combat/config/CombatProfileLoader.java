package io.github.zuyanh445.nexus.combat.config;

import io.github.zuyanh445.nexus.api.combat.CriticalStrike;
import io.github.zuyanh445.nexus.api.combat.DamageLimits;
import io.github.zuyanh445.nexus.api.combat.DamageProfile;
import io.github.zuyanh445.nexus.api.combat.DamageType;
import io.github.zuyanh445.nexus.combat.engine.CombatLimits;
import io.github.zuyanh445.nexus.combat.io.BoundedFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;

/**
 * Strict loader and validator for versioned combat profile YAML files.
 *
 * <p>All parsing and file I/O are pure Java and run on a background worker.
 * One profile is stored per {@code .yml} file. Unknown fields, duplicate YAML
 * keys, non-string keys, invalid IDs, non-finite or out-of-range numbers,
 * unsupported damage types, TRUE resistances and duplicate profile IDs are
 * rejected. SnakeYAML Engine returns plain values only; no scripts,
 * expressions, reflection or Java object construction are performed. File
 * count, file size, code point count, aliases and reported error count are
 * bounded.</p>
 */
public final class CombatProfileLoader {

    public static final int SUPPORTED_SCHEMA_VERSION = 1;
    public static final int MAX_REPORTED_ERRORS = 32;

    private static final Set<String> ROOT_FIELDS =
            Set.of("schema-version", "id", "armor", "resistances", "limits", "critical");
    private static final Set<String> LIMIT_FIELDS =
            Set.of("max-damage", "type-caps", "min-damage", "type-minimums");
    private static final Set<String> CRITICAL_FIELDS = Set.of("enabled", "chance", "multiplier");
    private static final Pattern PROFILE_ID =
            Pattern.compile("[a-z][a-z0-9_.-]{0,63}:[a-z][a-z0-9_./-]{0,127}");
    private static final Map<String, DamageType> BUILT_IN_KEYS = Map.of(
            "physical", DamageType.PHYSICAL,
            "fire", DamageType.FIRE,
            "ice", DamageType.ICE,
            "lightning", DamageType.LIGHTNING,
            "poison", DamageType.POISON,
            "arcane", DamageType.ARCANE);

    private final CombatLimits limits;

    public CombatProfileLoader(CombatLimits limits) {
        this.limits = Objects.requireNonNull(limits, "limits");
    }

    /**
     * Loads every profile {@code .yml} file from a directory.
     *
     * <p>The returned candidate snapshot includes the built-in
     * {@code nexus:default} profile. Any error rejects the whole directory so
     * the caller can preserve the last-known-good snapshot.</p>
     */
    public ProfileLoadOutcome loadDirectory(Path directory, Set<DamageType> supportedTypes) {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(supportedTypes, "supportedTypes");
        Path dir = directory.toAbsolutePath().normalize();
        List<String> errors = new ArrayList<>();
        String label = dir.getFileName() == null ? "profiles" : dir.getFileName().toString();
        Map<String, DamageType> supportedById = new HashMap<>();
        for (DamageType type : supportedTypes) {
            supportedById.put(type.id(), type);
        }
        try {
            Files.createDirectories(dir);
            List<Path> files;
            try (Stream<Path> stream = Files.list(dir)) {
                files = stream
                        .filter(Files::isRegularFile)
                        .filter(path -> path.getFileName().toString().endsWith(".yml"))
                        .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                        .toList();
            }
            if (files.size() > limits.maxProfileFiles()) {
                addError(errors, label + ": contains " + files.size()
                        + " .yml files; maximum is " + limits.maxProfileFiles());
                return new ProfileLoadOutcome(null, errors);
            }
            int maxFileProfiles = Math.max(0, limits.maxProfiles() - 1);
            if (files.size() > maxFileProfiles) {
                addError(errors, label + ": contains " + files.size()
                        + " profiles; maximum is " + limits.maxProfiles()
                        + " including built-in " + DamageProfile.DEFAULT_ID);
                return new ProfileLoadOutcome(null, errors);
            }
            Map<String, DamageProfile> profiles = new TreeMap<>();
            profiles.put(DamageProfile.DEFAULT_ID, DamageProfile.DEFAULT);
            Map<String, String> sources = new HashMap<>();
            sources.put(DamageProfile.DEFAULT_ID, "<built-in>");
            for (Path file : files) {
                String fileName = file.getFileName().toString();
                String yaml;
                try {
                    yaml = BoundedFiles.readUtf8(file, limits.maxProfileFileBytes());
                } catch (IOException error) {
                    addError(errors, fileName + ": " + safeMessage(error));
                    continue;
                }
                DamageProfile profile = parseDocument(fileName, yaml, supportedById, errors);
                if (profile == null) {
                    continue;
                }
                String previous = sources.get(profile.id());
                if (previous != null) {
                    addError(errors, fileName + ": id: duplicate profile ID '" + profile.id()
                            + "' (already defined in " + previous + ")");
                    continue;
                }
                profiles.put(profile.id(), profile);
                sources.put(profile.id(), fileName);
            }
            if (!errors.isEmpty()) {
                return new ProfileLoadOutcome(null, errors);
            }
            return new ProfileLoadOutcome(profiles, List.of());
        } catch (IOException error) {
            addError(errors, label + ": failed to read profiles directory: " + safeMessage(error));
            return new ProfileLoadOutcome(null, errors);
        }
    }

    private DamageProfile parseDocument(
            String fileName,
            String yaml,
            Map<String, DamageType> supportedById,
            List<String> outErrors) {
        List<String> errors = new ArrayList<>();
        Object root;
        try {
            root = loadYaml(fileName, yaml);
        } catch (RuntimeException error) {
            addError(errors, fileName + ": invalid YAML: " + safeMessage(error));
            copyErrors(errors, outErrors);
            return null;
        }
        if (!(root instanceof Map<?, ?> rawRoot)) {
            addError(errors, fileName + ": root must be a YAML mapping");
            copyErrors(errors, outErrors);
            return null;
        }
        checkStringKeys(rawRoot, fileName, "", errors);
        checkUnknownFields(rawRoot, ROOT_FIELDS, fileName, "", errors);

        Object schemaValue = rawRoot.get("schema-version");
        if (schemaValue == null) {
            addError(errors, formatError(fileName, "schema-version", "required field is missing"));
        } else if (!isIntegral(schemaValue)) {
            addError(errors, formatError(fileName, "schema-version", "must be an integer"));
        } else if (((Number) schemaValue).longValue() != SUPPORTED_SCHEMA_VERSION) {
            addError(errors, formatError(fileName, "schema-version",
                    "unsupported schema-version " + schemaValue
                            + " (supported: " + SUPPORTED_SCHEMA_VERSION + ")"));
        }

        String idText = requireString(rawRoot, "id", fileName, errors);
        String profileId = null;
        if (idText != null) {
            if (!PROFILE_ID.matcher(idText).matches()) {
                addError(errors, formatError(fileName, "id",
                        "invalid profile ID '" + idText + "' (must match " + PROFILE_ID.pattern() + ")"));
            } else if (DamageProfile.DEFAULT_ID.equals(idText)) {
                addError(errors, formatError(fileName, "id",
                        "profile ID '" + DamageProfile.DEFAULT_ID + "' is reserved for the built-in default profile"));
            } else {
                profileId = idText;
            }
        }

        double armor = 0.0;
        if (rawRoot.containsKey("armor")) {
            Double value = readNumber(rawRoot, "armor", fileName, "armor", errors);
            if (value != null) {
                if (value < 0.0 || value > DamageProfile.MAX_ARMOR) {
                    addError(errors, formatError(fileName, "armor",
                            "must be between 0 and " + DamageProfile.MAX_ARMOR));
                } else {
                    armor = value;
                }
            }
        }

        Map<DamageType, Double> resistances = new LinkedHashMap<>();
        if (rawRoot.containsKey("resistances")) {
            Object rawResistances = rawRoot.get("resistances");
            if (!(rawResistances instanceof Map<?, ?> resistanceMap)) {
                addError(errors, formatError(fileName, "resistances", "must be a mapping"));
            } else {
                for (Map.Entry<?, ?> entry : resistanceMap.entrySet()) {
                    if (!(entry.getKey() instanceof String key)) {
                        addError(errors, formatError(fileName, "resistances", "field names must be strings"));
                        continue;
                    }
                    String path = "resistances." + key;
                    DamageType type = resolveTypeKey(
                            fileName, path, key, false, supportedById, errors);
                    if (type == null) {
                        continue;
                    }
                    Object rawValue = entry.getValue();
                    if (!(rawValue instanceof Number number)) {
                        addError(errors, formatError(fileName, path, "must be a number"));
                        continue;
                    }
                    double value = number.doubleValue();
                    if (!Double.isFinite(value) || value < 0.0 || value > 1.0) {
                        addError(errors, formatError(fileName, path,
                                "must be finite and between 0 and 1"));
                        continue;
                    }
                    resistances.put(type, value);
                }
            }
        }

        DamageLimits profileLimits = parseLimits(rawRoot, fileName, supportedById, errors);
        CriticalStrike critical = parseCritical(rawRoot, fileName, errors);

        copyErrors(errors, outErrors);
        if (!errors.isEmpty() || profileId == null || profileLimits == null || critical == null) {
            return null;
        }
        try {
            return new DamageProfile(profileId, armor, resistances, profileLimits, critical);
        } catch (IllegalArgumentException error) {
            addError(outErrors, formatError(fileName, "profile", safeMessage(error)));
            return null;
        }
    }

    private CriticalStrike parseCritical(
            Map<?, ?> rawRoot, String fileName, List<String> errors) {
        if (!rawRoot.containsKey("critical")) {
            return CriticalStrike.DISABLED;
        }
        Object rawCritical = rawRoot.get("critical");
        if (!(rawCritical instanceof Map<?, ?> criticalMap)) {
            addError(errors, formatError(fileName, "critical", "must be a mapping"));
            return null;
        }
        int errorCountBefore = errors.size();
        checkStringKeys(criticalMap, fileName, "critical", errors);
        checkUnknownFields(criticalMap, CRITICAL_FIELDS, fileName, "critical", errors);
        Boolean enabled = null;
        if (!criticalMap.containsKey("enabled")) {
            addError(errors, formatError(fileName, "critical.enabled", "required field is missing"));
        } else {
            Object rawEnabled = criticalMap.get("enabled");
            if (!(rawEnabled instanceof Boolean value)) {
                addError(errors, formatError(fileName, "critical.enabled", "must be a boolean"));
            } else {
                enabled = value;
            }
        }
        double chance = 0.0;
        if (criticalMap.containsKey("chance")) {
            Double value = readNumber(
                    criticalMap, "chance", fileName, "critical.chance", errors);
            if (value != null) {
                if (value < CriticalStrike.MIN_CHANCE || value > CriticalStrike.MAX_CHANCE) {
                    addError(errors, formatError(fileName, "critical.chance",
                            "must be between " + CriticalStrike.MIN_CHANCE + " and "
                                    + CriticalStrike.MAX_CHANCE));
                } else {
                    chance = value;
                }
            }
        }
        double multiplier = 1.0;
        if (criticalMap.containsKey("multiplier")) {
            Double value = readNumber(
                    criticalMap, "multiplier", fileName, "critical.multiplier", errors);
            if (value != null) {
                if (value < CriticalStrike.MIN_MULTIPLIER
                        || value > CriticalStrike.MAX_MULTIPLIER) {
                    addError(errors, formatError(fileName, "critical.multiplier",
                            "must be between " + CriticalStrike.MIN_MULTIPLIER + " and "
                                    + CriticalStrike.MAX_MULTIPLIER));
                } else {
                    multiplier = value;
                }
            }
        }
        if (errors.size() != errorCountBefore || enabled == null) {
            return null;
        }
        try {
            return new CriticalStrike(enabled, chance, multiplier);
        } catch (IllegalArgumentException error) {
            addError(errors, formatError(fileName, "critical", safeMessage(error)));
            return null;
        }
    }

    private DamageLimits parseLimits(
            Map<?, ?> rawRoot,
            String fileName,
            Map<String, DamageType> supportedById,
            List<String> errors) {
        DamageLimits parsed = DamageLimits.defaults();
        if (!rawRoot.containsKey("limits")) {
            return parsed;
        }
        Object rawLimits = rawRoot.get("limits");
        if (!(rawLimits instanceof Map<?, ?> limitMap)) {
            addError(errors, formatError(fileName, "limits", "must be a mapping"));
            return null;
        }
        checkStringKeys(limitMap, fileName, "limits", errors);
        checkUnknownFields(limitMap, LIMIT_FIELDS, fileName, "limits", errors);

        double maxDamage = DamageLimits.MAX_CAP;
        if (limitMap.containsKey("max-damage")) {
            Double value = readNumber(limitMap, "max-damage", fileName, "limits.max-damage", errors);
            if (value != null) {
                if (value < 0.0 || value > DamageLimits.MAX_CAP) {
                    addError(errors, formatError(fileName, "limits.max-damage",
                            "must be between 0 and " + DamageLimits.MAX_CAP));
                } else {
                    maxDamage = value;
                }
            }
        }

        double minDamage = DamageLimits.DEFAULT_MIN_DAMAGE;
        if (limitMap.containsKey("min-damage")) {
            Double value = readNumber(limitMap, "min-damage", fileName, "limits.min-damage", errors);
            if (value != null) {
                if (value < 0.0 || value > DamageLimits.MAX_CAP) {
                    addError(errors, formatError(fileName, "limits.min-damage",
                            "must be between 0 and " + DamageLimits.MAX_CAP));
                } else {
                    minDamage = value;
                }
            }
        }

        Map<DamageType, Double> typeCaps = new LinkedHashMap<>();
        Map<DamageType, String> capKeys = new LinkedHashMap<>();
        if (limitMap.containsKey("type-caps")) {
            Object rawCaps = limitMap.get("type-caps");
            if (!(rawCaps instanceof Map<?, ?> capMap)) {
                addError(errors, formatError(fileName, "limits.type-caps", "must be a mapping"));
            } else {
                for (Map.Entry<?, ?> entry : capMap.entrySet()) {
                    if (!(entry.getKey() instanceof String key)) {
                        addError(errors, formatError(
                                fileName, "limits.type-caps", "field names must be strings"));
                        continue;
                    }
                    String path = "limits.type-caps." + key;
                    DamageType type = resolveTypeKey(
                            fileName, path, key, normalizeTypeKey(key), true,
                            supportedById, errors);
                    if (type == null) {
                        continue;
                    }
                    String previousKey = capKeys.get(type);
                    if (previousKey != null) {
                        addError(errors, formatError(fileName, path,
                                "duplicate key for damage type '" + type.id()
                                        + "' (already defined by '" + previousKey + "')"));
                        continue;
                    }
                    capKeys.put(type, key);
                    Object rawValue = entry.getValue();
                    if (!(rawValue instanceof Number number)) {
                        addError(errors, formatError(fileName, path, "must be a number"));
                        continue;
                    }
                    double value = number.doubleValue();
                    if (!Double.isFinite(value) || value < 0.0 || value > DamageLimits.MAX_CAP) {
                        addError(errors, formatError(fileName, path,
                                "must be finite and between 0 and " + DamageLimits.MAX_CAP));
                        continue;
                    }
                    typeCaps.put(type, value);
                }
            }
        }
        Map<DamageType, Double> typeMinimums = new LinkedHashMap<>();
        Map<DamageType, String> minimumKeys = new LinkedHashMap<>();
        if (limitMap.containsKey("type-minimums")) {
            Object rawMinimums = limitMap.get("type-minimums");
            if (!(rawMinimums instanceof Map<?, ?> minimumMap)) {
                addError(errors, formatError(fileName, "limits.type-minimums", "must be a mapping"));
            } else {
                for (Map.Entry<?, ?> entry : minimumMap.entrySet()) {
                    if (!(entry.getKey() instanceof String key)) {
                        addError(errors, formatError(
                                fileName, "limits.type-minimums", "field names must be strings"));
                        continue;
                    }
                    String path = "limits.type-minimums." + key;
                    DamageType type = resolveTypeKey(
                            fileName, path, key, normalizeTypeKey(key), true,
                            supportedById, errors);
                    if (type == null) {
                        continue;
                    }
                    String previousKey = minimumKeys.get(type);
                    if (previousKey != null) {
                        addError(errors, formatError(fileName, path,
                                "duplicate key for damage type '" + type.id()
                                        + "' (already defined by '" + previousKey + "')"));
                        continue;
                    }
                    minimumKeys.put(type, key);
                    Object rawValue = entry.getValue();
                    if (!(rawValue instanceof Number number)) {
                        addError(errors, formatError(fileName, path, "must be a number"));
                        continue;
                    }
                    double value = number.doubleValue();
                    if (!Double.isFinite(value) || value < 0.0 || value > DamageLimits.MAX_CAP) {
                        addError(errors, formatError(fileName, path,
                                "must be finite and between 0 and " + DamageLimits.MAX_CAP));
                        continue;
                    }
                    typeMinimums.put(type, value);
                }
            }
        }
        try {
            return new DamageLimits(maxDamage, typeCaps, minDamage, typeMinimums);
        } catch (IllegalArgumentException error) {
            addError(errors, formatError(fileName, "limits", safeMessage(error)));
            return null;
        }
    }

    private DamageType resolveTypeKey(
            String fileName,
            String path,
            String key,
            boolean allowTrue,
            Map<String, DamageType> supportedById,
            List<String> errors) {
        return resolveTypeKey(fileName, path, key, key, allowTrue, supportedById, errors);
    }

    private DamageType resolveTypeKey(
            String fileName,
            String path,
            String displayKey,
            String resolvedKey,
            boolean allowTrue,
            Map<String, DamageType> supportedById,
            List<String> errors) {
        if (resolvedKey.equalsIgnoreCase("true")) {
            if (allowTrue) {
                return DamageType.TRUE;
            }
            addError(errors, formatError(fileName, path,
                    "TRUE damage cannot have a resistance entry"));
            return null;
        }
        DamageType builtIn = BUILT_IN_KEYS.get(resolvedKey);
        if (builtIn != null) {
            return builtIn;
        }
        DamageType custom = supportedById.get(resolvedKey);
        if (custom != null && !custom.isBuiltIn()) {
            return custom;
        }
        addError(errors, formatError(fileName, path,
                "unsupported damage type '" + displayKey + "'"));
        return null;
    }

    private static String normalizeTypeKey(String key) {
        return key.strip().toLowerCase(Locale.ROOT);
    }

    private static String requireString(
            Map<?, ?> parent, String field, String fileName, List<String> errors) {
        if (!parent.containsKey(field)) {
            addError(errors, formatError(fileName, field, "required field is missing"));
            return null;
        }
        Object value = parent.get(field);
        if (!(value instanceof String text)) {
            addError(errors, formatError(fileName, field, "must be a string"));
            return null;
        }
        return text;
    }

    private static Double readNumber(
            Map<?, ?> parent, String field, String fileName, String path, List<String> errors) {
        Object value = parent.get(field);
        if (!(value instanceof Number number)) {
            addError(errors, formatError(fileName, path, "must be a number"));
            return null;
        }
        double parsed = number.doubleValue();
        if (!Double.isFinite(parsed)) {
            addError(errors, formatError(fileName, path, "must be finite"));
            return null;
        }
        return parsed;
    }

    private static void checkStringKeys(
            Map<?, ?> map, String fileName, String base, List<String> errors) {
        for (Object key : map.keySet()) {
            if (!(key instanceof String)) {
                String path = base == null || base.isEmpty() ? "" : base;
                addError(errors, formatError(fileName, path, "field names must be strings"));
            }
        }
    }

    private static void checkUnknownFields(
            Map<?, ?> map,
            Set<String> allowed,
            String fileName,
            String base,
            List<String> errors) {
        for (Object key : map.keySet()) {
            if (key instanceof String text && !allowed.contains(text)) {
                String path = base == null || base.isEmpty() ? text : base + "." + text;
                addError(errors, formatError(fileName, path, "unknown field"));
            }
        }
    }

    private Object loadYaml(String fileName, String content) {
        int maxCodePoints = limits.maxProfileCodePoints();
        int codePointCount = content.codePointCount(0, content.length());
        if (codePointCount > maxCodePoints) {
            throw new IllegalArgumentException(
                    "YAML exceeds the limit of " + maxCodePoints + " code points");
        }
        LoadSettings settings = LoadSettings.builder()
                .setLabel(fileName)
                .setAllowDuplicateKeys(false)
                .setCodePointLimit(maxCodePoints)
                .setMaxAliasesForCollections(limits.maxProfileAliases())
                .build();
        java.util.Iterator<Object> documents = new Load(settings).loadAllFromString(content).iterator();
        if (!documents.hasNext()) {
            throw new IllegalArgumentException("YAML document is empty");
        }
        Object first = documents.next();
        if (documents.hasNext()) {
            throw new IllegalArgumentException("multiple YAML documents are not allowed");
        }
        return first;
    }

    private static boolean isIntegral(Object value) {
        return value instanceof Integer || value instanceof Long;
    }

    private static void copyErrors(List<String> source, List<String> target) {
        for (String error : source) {
            addError(target, error);
        }
    }

    private static void addError(List<String> errors, String message) {
        if (errors.size() < MAX_REPORTED_ERRORS) {
            errors.add(message);
        } else if (errors.size() == MAX_REPORTED_ERRORS) {
            errors.add("additional errors omitted (maximum " + MAX_REPORTED_ERRORS + " reported)");
        }
    }

    private static String formatError(String fileName, String field, String message) {
        StringBuilder builder = new StringBuilder(fileName);
        if (field != null && !field.isEmpty()) {
            builder.append(": ").append(field);
        }
        builder.append(": ").append(singleLine(message));
        return builder.toString();
    }

    private static String safeMessage(Throwable error) {
        Throwable cause = error;
        while ((cause instanceof java.util.concurrent.CompletionException
                || cause instanceof java.util.concurrent.ExecutionException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        if (message == null || message.isBlank()) {
            message = cause.getClass().getSimpleName();
        }
        return singleLine(message);
    }

    private static String singleLine(String text) {
        String collapsed = text.replaceAll("\\s+", " ").trim();
        if (collapsed.length() > 500) {
            return collapsed.substring(0, 497) + "...";
        }
        return collapsed;
    }
}
