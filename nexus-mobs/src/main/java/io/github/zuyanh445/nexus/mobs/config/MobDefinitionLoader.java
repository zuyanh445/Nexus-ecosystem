package io.github.zuyanh445.nexus.mobs.config;

import io.github.zuyanh445.nexus.api.mobs.BossConfig;
import io.github.zuyanh445.nexus.api.mobs.DropEntry;
import io.github.zuyanh445.nexus.api.mobs.DropTable;
import io.github.zuyanh445.nexus.api.mobs.MobAttribute;
import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import io.github.zuyanh445.nexus.api.mobs.MobEquipmentSlot;
import io.github.zuyanh445.nexus.api.mobs.MobIdentifiers;
import io.github.zuyanh445.nexus.mobs.engine.MobLimits;
import io.github.zuyanh445.nexus.mobs.io.BoundedFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;

/**
 * Strict loader and validator for versioned mob definition YAML files.
 *
 * <p>All parsing and file I/O are pure Java and run on a background worker.
 * One mob is stored per {@code .yml} file. Unknown fields, duplicate YAML
 * keys, non-string keys, invalid IDs, unsupported entity types, unsupported
 * attributes, invalid equipment item identifiers, invalid drop tables, invalid
 * boss configuration and duplicate mob IDs across files are rejected. SnakeYAML
 * Engine returns plain values only; no scripts, expressions, reflection or Java
 * object construction are performed. File count, definition count, file size,
 * code point count, aliases and reported error count are bounded.</p>
 */
public final class MobDefinitionLoader {

    public static final int SUPPORTED_SCHEMA_VERSION = 1;
    public static final int MAX_REPORTED_ERRORS = 32;

    private static final Set<String> ROOT_FIELDS = Set.of(
            "schema-version", "id", "entity-type", "display-name",
            "attributes", "equipment", "drops", "boss");
    private static final Set<String> DROP_FIELDS = Set.of(
            "id", "item", "weight", "min-quantity", "max-quantity");
    private static final Set<String> BOSS_FIELDS = Set.of(
            "transition-threshold", "transition-cooldown-ticks");

    private final MobLimits limits;

    public MobDefinitionLoader(MobLimits limits) {
        this.limits = Objects.requireNonNull(limits, "limits");
    }

    /**
     * Loads every mob {@code .yml} file from a directory.
     *
     * <p>The returned candidate catalog is complete only when every file is
     * valid and all mob IDs are unique. Any error rejects the whole directory
     * so the caller can preserve the last-known-good catalog.</p>
     */
    public MobLoadOutcome loadDirectory(Path directory) {
        Objects.requireNonNull(directory, "directory");
        Path dir = directory.toAbsolutePath().normalize();
        List<String> errors = new ArrayList<>();
        String label = dir.getFileName() == null ? "mobs" : dir.getFileName().toString();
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
            if (files.size() > limits.maxMobFiles()) {
                addError(errors, label + ": contains " + files.size()
                        + " .yml files; maximum is " + limits.maxMobFiles());
                return new MobLoadOutcome(null, errors);
            }
            if (files.size() > limits.maxDefinitions()) {
                addError(errors, label + ": contains " + files.size()
                        + " mob definitions; maximum is " + limits.maxDefinitions());
                return new MobLoadOutcome(null, errors);
            }
            Map<String, MobDefinition> definitions = new TreeMap<>();
            Map<String, String> sources = new HashMap<>();
            for (Path file : files) {
                String fileName = file.getFileName().toString();
                String yaml;
                try {
                    yaml = BoundedFiles.readUtf8(file, limits.maxMobFileBytes());
                } catch (IOException error) {
                    addError(errors, fileName + ": " + safeMessage(error));
                    continue;
                }
                MobDefinition definition = parseDocument(fileName, yaml, errors);
                if (definition == null) {
                    continue;
                }
                String previous = sources.get(definition.id());
                if (previous != null) {
                    addError(errors, formatError(fileName, definition.id(), "id",
                            "duplicate mob ID '" + definition.id()
                                    + "' (already defined in " + previous + ")"));
                    continue;
                }
                definitions.put(definition.id(), definition);
                sources.put(definition.id(), fileName);
            }
            if (!errors.isEmpty()) {
                return new MobLoadOutcome(null, errors);
            }
            return new MobLoadOutcome(definitions, List.of());
        } catch (IOException error) {
            addError(errors, label + ": failed to read mobs directory: " + safeMessage(error));
            return new MobLoadOutcome(null, errors);
        }
    }

    private MobDefinition parseDocument(String fileName, String yaml, List<String> outErrors) {
        List<String> errors = new ArrayList<>();
        Object root;
        try {
            root = loadYaml(fileName, yaml);
        } catch (RuntimeException error) {
            addError(outErrors, fileName + ": invalid YAML: " + safeMessage(error));
            return null;
        }
        if (!(root instanceof Map<?, ?> rawRoot)) {
            addError(outErrors, formatError(fileName, null, "root", "must be a YAML mapping"));
            return null;
        }
        checkStringKeys(rawRoot, fileName, null, "", errors);

        int schemaVersion = -1;
        boolean schemaValid = false;
        if (!rawRoot.containsKey("schema-version")) {
            addError(errors, formatError(fileName, null, "schema-version",
                    "required field is missing"));
        } else {
            Object schemaValue = rawRoot.get("schema-version");
            if (!isIntegral(schemaValue)) {
                addError(errors, formatError(fileName, null, "schema-version", "must be an integer"));
            } else if (((Number) schemaValue).longValue() != SUPPORTED_SCHEMA_VERSION) {
                addError(errors, formatError(fileName, null, "schema-version",
                        "unsupported schema-version " + schemaValue
                                + " (supported: " + SUPPORTED_SCHEMA_VERSION + ")"));
            } else {
                schemaVersion = SUPPORTED_SCHEMA_VERSION;
                schemaValid = true;
            }
        }

        String mobId = null;
        if (!rawRoot.containsKey("id")) {
            addError(errors, formatError(fileName, null, "id", "required field is missing"));
        } else {
            Object idValue = rawRoot.get("id");
            if (!(idValue instanceof String idText)) {
                addError(errors, formatError(fileName, null, "id", "must be a string"));
            } else if (!MobIdentifiers.isValidNamespacedId(idText)) {
                addError(errors, formatError(fileName, null, "id",
                        "invalid mob ID '" + idText + "' (must match "
                                + MobIdentifiers.NAMESPACED_ID.pattern() + ")"));
            } else {
                mobId = idText;
            }
        }

        checkUnknownFields(rawRoot, ROOT_FIELDS, fileName, mobId, "", errors);

        String entityType = null;
        if (!rawRoot.containsKey("entity-type")) {
            addError(errors, formatError(fileName, mobId, "entity-type",
                    "required field is missing"));
        } else {
            Object typeValue = rawRoot.get("entity-type");
            if (!(typeValue instanceof String typeText)) {
                addError(errors, formatError(fileName, mobId, "entity-type", "must be a string"));
            } else if (!MobDefinition.isSupportedEntityType(typeText)) {
                addError(errors, formatError(fileName, mobId, "entity-type",
                        "unsupported vanilla entity type '" + typeText + "'"));
            } else {
                entityType = typeText;
            }
        }

        String displayName = null;
        if (rawRoot.containsKey("display-name")) {
            Object displayValue = rawRoot.get("display-name");
            if (!(displayValue instanceof String displayText)) {
                addError(errors, formatError(fileName, mobId, "display-name", "must be a string"));
            } else {
                try {
                    displayName = MobDefinition.validateDisplayName(displayText);
                } catch (IllegalArgumentException error) {
                    addError(errors, formatError(fileName, mobId, "display-name",
                            safeMessage(error)));
                }
            }
        }

        Map<MobAttribute, Double> attributes = parseAttributes(rawRoot, fileName, mobId, errors);
        Map<MobEquipmentSlot, String> equipment = parseEquipment(rawRoot, fileName, mobId, errors);
        DropTable drops = parseDrops(rawRoot, fileName, mobId, errors);
        BossConfig boss = parseBoss(rawRoot, fileName, mobId, errors);

        copyErrors(errors, outErrors);
        if (!errors.isEmpty() || !schemaValid || mobId == null || entityType == null
                || attributes == null || equipment == null || drops == null) {
            return null;
        }
        try {
            return new MobDefinition(
                    schemaVersion, mobId, entityType, displayName, attributes, equipment, drops, boss);
        } catch (IllegalArgumentException error) {
            addError(outErrors, formatError(fileName, mobId, "", safeMessage(error)));
            return null;
        }
    }

    private Map<MobAttribute, Double> parseAttributes(
            Map<?, ?> rawRoot, String fileName, String mobId, List<String> errors) {
        if (!rawRoot.containsKey("attributes")) {
            return Map.of();
        }
        Object rawAttributes = rawRoot.get("attributes");
        if (!(rawAttributes instanceof Map<?, ?> attributeMap)) {
            addError(errors, formatError(fileName, mobId, "attributes", "must be a mapping"));
            return null;
        }
        int errorCountBefore = errors.size();
        checkStringKeys(attributeMap, fileName, mobId, "attributes", errors);
        Map<MobAttribute, Double> attributes = new EnumMap<>(MobAttribute.class);
        for (Map.Entry<?, ?> entry : attributeMap.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                continue;
            }
            String path = "attributes." + key;
            MobAttribute attribute = MobAttribute.byId(key).orElse(null);
            if (attribute == null) {
                addError(errors, formatError(fileName, mobId, path,
                        "unsupported attribute ID '" + key + "'"));
                continue;
            }
            Object rawValue = entry.getValue();
            if (!(rawValue instanceof Number number)) {
                addError(errors, formatError(fileName, mobId, path, "must be a number"));
                continue;
            }
            double value = number.doubleValue();
            if (!Double.isFinite(value)) {
                addError(errors, formatError(fileName, mobId, path, "must be finite"));
                continue;
            }
            if (!attribute.accepts(value)) {
                addError(errors, formatError(fileName, mobId, path,
                        "must be between " + attribute.minValue() + " and "
                                + attribute.maxValue()));
                continue;
            }
            attributes.put(attribute, value);
        }
        return errors.size() == errorCountBefore ? attributes : null;
    }

    private Map<MobEquipmentSlot, String> parseEquipment(
            Map<?, ?> rawRoot, String fileName, String mobId, List<String> errors) {
        if (!rawRoot.containsKey("equipment")) {
            return Map.of();
        }
        Object rawEquipment = rawRoot.get("equipment");
        if (!(rawEquipment instanceof Map<?, ?> equipmentMap)) {
            addError(errors, formatError(fileName, mobId, "equipment", "must be a mapping"));
            return null;
        }
        int errorCountBefore = errors.size();
        checkStringKeys(equipmentMap, fileName, mobId, "equipment", errors);
        Map<MobEquipmentSlot, String> equipment = new EnumMap<>(MobEquipmentSlot.class);
        for (Map.Entry<?, ?> entry : equipmentMap.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                continue;
            }
            String path = "equipment." + key;
            MobEquipmentSlot slot = MobEquipmentSlot.byId(key).orElse(null);
            if (slot == null) {
                addError(errors, formatError(fileName, mobId, path,
                        "unsupported equipment slot '" + key + "'"));
                continue;
            }
            Object rawValue = entry.getValue();
            if (!(rawValue instanceof String itemId)) {
                addError(errors, formatError(fileName, mobId, path, "must be a string"));
                continue;
            }
            if (!MobIdentifiers.isValidItemId(itemId)) {
                addError(errors, formatError(fileName, mobId, path,
                        "invalid item identifier '" + itemId + "' (must match "
                                + MobIdentifiers.ITEM_ID.pattern() + ")"));
                continue;
            }
            equipment.put(slot, itemId);
        }
        return errors.size() == errorCountBefore ? equipment : null;
    }

    private DropTable parseDrops(
            Map<?, ?> rawRoot, String fileName, String mobId, List<String> errors) {
        if (!rawRoot.containsKey("drops")) {
            return DropTable.EMPTY;
        }
        Object rawDrops = rawRoot.get("drops");
        if (!(rawDrops instanceof List<?> dropList)) {
            addError(errors, formatError(fileName, mobId, "drops", "must be a list"));
            return null;
        }
        int errorCountBefore = errors.size();
        if (dropList.size() > DropTable.MAX_ENTRIES) {
            addError(errors, formatError(fileName, mobId, "drops",
                    "contains " + dropList.size() + " entries; maximum is "
                            + DropTable.MAX_ENTRIES));
            return null;
        }
        List<DropEntry> entries = new ArrayList<>();
        Set<String> entryIds = new HashSet<>();
        for (int index = 0; index < dropList.size(); index++) {
            String base = "drops[" + index + "]";
            Object rawEntry = dropList.get(index);
            if (!(rawEntry instanceof Map<?, ?> entryMap)) {
                addError(errors, formatError(fileName, mobId, base, "must be a mapping"));
                continue;
            }
            int entryErrorsBefore = errors.size();
            checkStringKeys(entryMap, fileName, mobId, base, errors);
            checkUnknownFields(entryMap, DROP_FIELDS, fileName, mobId, base, errors);

            String entryId = readRequiredString(
                    entryMap, "id", fileName, mobId, base + ".id", errors);
            if (entryId != null && !MobIdentifiers.isValidNamespacedId(entryId)) {
                addError(errors, formatError(fileName, mobId, base + ".id",
                        "invalid drop entry ID '" + entryId + "' (must match "
                                + MobIdentifiers.NAMESPACED_ID.pattern() + ")"));
                entryId = null;
            }
            if (entryId != null && !entryIds.add(entryId)) {
                addError(errors, formatError(fileName, mobId, base + ".id",
                        "duplicate drop entry ID '" + entryId + "'"));
                entryId = null;
            }

            String itemId = readRequiredString(
                    entryMap, "item", fileName, mobId, base + ".item", errors);
            if (itemId != null && !MobIdentifiers.isValidItemId(itemId)) {
                addError(errors, formatError(fileName, mobId, base + ".item",
                        "invalid item identifier '" + itemId + "' (must match "
                                + MobIdentifiers.ITEM_ID.pattern() + ")"));
                itemId = null;
            }

            Double weight = readRequiredFiniteNumber(
                    entryMap, "weight", fileName, mobId, base + ".weight", errors);
            if (weight != null && (weight <= 0.0 || weight > DropEntry.MAX_WEIGHT)) {
                addError(errors, formatError(fileName, mobId, base + ".weight",
                        "must be greater than 0 and at most " + DropEntry.MAX_WEIGHT));
                weight = null;
            }

            Integer minQuantity = readRequiredInteger(
                    entryMap, "min-quantity", fileName, mobId, base + ".min-quantity", errors);
            if (minQuantity != null && (minQuantity < DropEntry.MIN_QUANTITY
                    || minQuantity > DropEntry.MAX_QUANTITY)) {
                addError(errors, formatError(fileName, mobId, base + ".min-quantity",
                        "must be between " + DropEntry.MIN_QUANTITY + " and "
                                + DropEntry.MAX_QUANTITY));
                minQuantity = null;
            }

            Integer maxQuantity = readRequiredInteger(
                    entryMap, "max-quantity", fileName, mobId, base + ".max-quantity", errors);
            if (maxQuantity != null && (maxQuantity < DropEntry.MIN_QUANTITY
                    || maxQuantity > DropEntry.MAX_QUANTITY)) {
                addError(errors, formatError(fileName, mobId, base + ".max-quantity",
                        "must be between " + DropEntry.MIN_QUANTITY + " and "
                                + DropEntry.MAX_QUANTITY));
                maxQuantity = null;
            }
            if (minQuantity != null && maxQuantity != null && maxQuantity < minQuantity) {
                addError(errors, formatError(fileName, mobId, base + ".max-quantity",
                        "must not be less than min-quantity (" + minQuantity + ")"));
                maxQuantity = null;
            }

            if (errors.size() != entryErrorsBefore || entryId == null || itemId == null
                    || weight == null || minQuantity == null || maxQuantity == null) {
                continue;
            }
            try {
                entries.add(new DropEntry(entryId, itemId, weight, minQuantity, maxQuantity));
            } catch (IllegalArgumentException error) {
                addError(errors, formatError(fileName, mobId, base, safeMessage(error)));
            }
        }
        if (errors.size() != errorCountBefore) {
            return null;
        }
        if (entries.isEmpty()) {
            return DropTable.EMPTY;
        }
        try {
            return new DropTable(entries);
        } catch (IllegalArgumentException error) {
            addError(errors, formatError(fileName, mobId, "drops", safeMessage(error)));
            return null;
        }
    }

    private BossConfig parseBoss(
            Map<?, ?> rawRoot, String fileName, String mobId, List<String> errors) {
        if (!rawRoot.containsKey("boss")) {
            return null;
        }
        Object rawBoss = rawRoot.get("boss");
        if (!(rawBoss instanceof Map<?, ?> bossMap)) {
            addError(errors, formatError(fileName, mobId, "boss", "must be a mapping"));
            return null;
        }
        int errorCountBefore = errors.size();
        checkStringKeys(bossMap, fileName, mobId, "boss", errors);
        checkUnknownFields(bossMap, BOSS_FIELDS, fileName, mobId, "boss", errors);

        Double threshold = readRequiredFiniteNumber(
                bossMap, "transition-threshold", fileName, mobId,
                "boss.transition-threshold", errors);
        if (threshold != null && (threshold <= 0.0 || threshold >= 1.0)) {
            addError(errors, formatError(fileName, mobId, "boss.transition-threshold",
                    "must be strictly between 0 and 1"));
            threshold = null;
        }
        Integer cooldown = readRequiredInteger(
                bossMap, "transition-cooldown-ticks", fileName, mobId,
                "boss.transition-cooldown-ticks", errors);
        if (cooldown != null && (cooldown < 0 || cooldown > BossConfig.MAX_COOLDOWN_TICKS)) {
            addError(errors, formatError(fileName, mobId, "boss.transition-cooldown-ticks",
                    "must be between 0 and " + BossConfig.MAX_COOLDOWN_TICKS));
            cooldown = null;
        }
        if (errors.size() != errorCountBefore || threshold == null || cooldown == null) {
            return null;
        }
        try {
            return new BossConfig(threshold, cooldown);
        } catch (IllegalArgumentException error) {
            addError(errors, formatError(fileName, mobId, "boss", safeMessage(error)));
            return null;
        }
    }

    private Object loadYaml(String fileName, String content) {
        int maxCodePoints = limits.maxMobCodePoints();
        int codePointCount = content.codePointCount(0, content.length());
        if (codePointCount > maxCodePoints) {
            throw new IllegalArgumentException(
                    "YAML exceeds the limit of " + maxCodePoints + " code points");
        }
        LoadSettings settings = LoadSettings.builder()
                .setLabel(fileName)
                .setAllowDuplicateKeys(false)
                .setCodePointLimit(maxCodePoints)
                .setMaxAliasesForCollections(limits.maxMobAliases())
                .build();
        Iterator<Object> documents = new Load(settings).loadAllFromString(content).iterator();
        if (!documents.hasNext()) {
            throw new IllegalArgumentException("YAML document is empty");
        }
        Object first = documents.next();
        if (documents.hasNext()) {
            throw new IllegalArgumentException("multiple YAML documents are not allowed");
        }
        return first;
    }

    private static String readRequiredString(
            Map<?, ?> parent,
            String field,
            String fileName,
            String mobId,
            String path,
            List<String> errors) {
        if (!parent.containsKey(field)) {
            addError(errors, formatError(fileName, mobId, path, "required field is missing"));
            return null;
        }
        Object value = parent.get(field);
        if (!(value instanceof String text)) {
            addError(errors, formatError(fileName, mobId, path, "must be a string"));
            return null;
        }
        return text;
    }

    private static Double readRequiredFiniteNumber(
            Map<?, ?> parent,
            String field,
            String fileName,
            String mobId,
            String path,
            List<String> errors) {
        if (!parent.containsKey(field)) {
            addError(errors, formatError(fileName, mobId, path, "required field is missing"));
            return null;
        }
        Object value = parent.get(field);
        if (!(value instanceof Number number)) {
            addError(errors, formatError(fileName, mobId, path, "must be a number"));
            return null;
        }
        double parsed = number.doubleValue();
        if (!Double.isFinite(parsed)) {
            addError(errors, formatError(fileName, mobId, path, "must be finite"));
            return null;
        }
        return parsed;
    }

    private static Integer readRequiredInteger(
            Map<?, ?> parent,
            String field,
            String fileName,
            String mobId,
            String path,
            List<String> errors) {
        if (!parent.containsKey(field)) {
            addError(errors, formatError(fileName, mobId, path, "required field is missing"));
            return null;
        }
        Object value = parent.get(field);
        if (!isIntegral(value)) {
            addError(errors, formatError(fileName, mobId, path, "must be an integer"));
            return null;
        }
        long parsed = ((Number) value).longValue();
        if (parsed < Integer.MIN_VALUE || parsed > Integer.MAX_VALUE) {
            addError(errors, formatError(fileName, mobId, path, "integer value is out of range"));
            return null;
        }
        return (int) parsed;
    }

    private static boolean isIntegral(Object value) {
        return value instanceof Integer || value instanceof Long;
    }

    private static void checkStringKeys(
            Map<?, ?> map, String fileName, String mobId, String base, List<String> errors) {
        for (Object key : map.keySet()) {
            if (!(key instanceof String)) {
                addError(errors, formatError(fileName, mobId, base, "field names must be strings"));
            }
        }
    }

    private static void checkUnknownFields(
            Map<?, ?> map,
            Set<String> allowed,
            String fileName,
            String mobId,
            String base,
            List<String> errors) {
        for (Object key : map.keySet()) {
            if (key instanceof String text && !allowed.contains(text)) {
                String path = base == null || base.isEmpty() ? text : base + "." + text;
                addError(errors, formatError(fileName, mobId, path, "unknown field"));
            }
        }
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

    private static String formatError(
            String fileName, String mobId, String field, String message) {
        StringBuilder builder = new StringBuilder(fileName).append(": ");
        if (mobId != null) {
            builder.append("mob '").append(mobId).append("': ");
        }
        if (field != null && !field.isEmpty()) {
            builder.append(field).append(": ");
        }
        builder.append(singleLine(message));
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
