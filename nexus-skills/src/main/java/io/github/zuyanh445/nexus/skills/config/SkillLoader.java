package io.github.zuyanh445.nexus.skills.config;

import io.github.zuyanh445.nexus.api.skills.SkillAction;
import io.github.zuyanh445.nexus.api.skills.SkillCondition;
import io.github.zuyanh445.nexus.api.skills.SkillConfigException;
import io.github.zuyanh445.nexus.api.skills.SkillDefinition;
import io.github.zuyanh445.nexus.api.skills.SkillLimits;
import io.github.zuyanh445.nexus.api.skills.TargetSelector;
import io.github.zuyanh445.nexus.skills.engine.ChainAction;
import io.github.zuyanh445.nexus.skills.engine.CompiledSkill;
import io.github.zuyanh445.nexus.skills.engine.SimpleActionRegistry;
import io.github.zuyanh445.nexus.skills.engine.SimpleConditionRegistry;
import io.github.zuyanh445.nexus.skills.engine.SimpleTargetSelectorRegistry;
import io.github.zuyanh445.nexus.skills.engine.SimpleTriggerRegistry;
import io.github.zuyanh445.nexus.skills.engine.SkillCatalog;
import io.github.zuyanh445.nexus.skills.io.BoundedFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;

/**
 * Strict loader and validator for skill definition YAML files.
 *
 * <p>All parsing and file I/O is pure Java and runs on a background worker.
 * Errors always contain the source file, the skill ID when known, and the
 * invalid field path. Unknown fields, unknown types, wrong types and
 * out-of-range values are rejected.</p>
 */
public final class SkillLoader {

    public static final int SUPPORTED_SCHEMA_VERSION = 1;
    public static final int MAX_FILES = 64;
    public static final int MAX_FILE_BYTES = 64 * 1024;
    public static final int MAX_CODE_POINTS = 64 * 1024;
    public static final int MAX_ALIASES = 20;
    public static final int MAX_SKILLS = 256;
    public static final int MAX_CONDITIONS_PER_SKILL = 32;
    public static final int MAX_COOLDOWN_TICKS = 72_000;

    private static final Set<String> ROOT_FIELDS = Set.of("schema-version", "skills");
    private static final Set<String> SKILL_FIELDS = Set.of(
            "trigger", "cooldown-ticks", "conditions", "target", "target-options", "actions");

    private final SkillLimits limits;
    private final SimpleTriggerRegistry triggers;
    private final SimpleConditionRegistry conditions;
    private final SimpleTargetSelectorRegistry targets;
    private final SimpleActionRegistry actions;

    public SkillLoader(
            SkillLimits limits,
            SimpleTriggerRegistry triggers,
            SimpleConditionRegistry conditions,
            SimpleTargetSelectorRegistry targets,
            SimpleActionRegistry actions) {
        this.limits = Objects.requireNonNull(limits, "limits");
        this.triggers = Objects.requireNonNull(triggers, "triggers");
        this.conditions = Objects.requireNonNull(conditions, "conditions");
        this.targets = Objects.requireNonNull(targets, "targets");
        this.actions = Objects.requireNonNull(actions, "actions");
    }

    /** Loads every {@code *.yml} file in a skills directory. */
    public SkillLoadOutcome loadDirectory(Path directory) {
        Objects.requireNonNull(directory, "directory");
        Path dir = directory.toAbsolutePath().normalize();
        List<String> errors = new ArrayList<>();
        String dirLabel = dir.getFileName() == null ? "skills" : dir.getFileName().toString();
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
            if (files.size() > MAX_FILES) {
                errors.add(dirLabel + ": contains " + files.size()
                        + " .yml files; maximum is " + MAX_FILES);
                return new SkillLoadOutcome(null, errors);
            }
            Map<String, ParsedSkill> parsed = new LinkedHashMap<>();
            List<PendingChainRef> chainRefs = new ArrayList<>();
            for (Path file : files) {
                String fileName = file.getFileName().toString();
                String yaml;
                try {
                    yaml = BoundedFiles.readUtf8(file, MAX_FILE_BYTES);
                } catch (IOException error) {
                    errors.add(fileName + ": " + safeMessage(error));
                    continue;
                }
                FileParse result = parseDocument(fileName, yaml);
                errors.addAll(result.errors());
                for (ParsedSkill skill : result.skills()) {
                    ParsedSkill previous = parsed.get(skill.definition().id());
                    if (previous != null) {
                        errors.add(formatError(fileName, skill.definition().id(), "skills",
                                "duplicate skill ID (already defined in " + previous.definition().source() + ")"));
                        continue;
                    }
                    if (parsed.size() >= MAX_SKILLS) {
                        errors.add(formatError(fileName, skill.definition().id(), "skills",
                                "skill count exceeds maximum of " + MAX_SKILLS));
                        continue;
                    }
                    parsed.put(skill.definition().id(), skill);
                    chainRefs.addAll(result.chainRefs().stream()
                            .filter(ref -> ref.skillId().equals(skill.definition().id()))
                            .toList());
                }
                // File-level chain references may belong to skills rejected by this file's errors.
            }
            if (!errors.isEmpty()) {
                return new SkillLoadOutcome(null, errors);
            }
            for (PendingChainRef ref : chainRefs) {
                if (!parsed.containsKey(ref.targetSkillId())) {
                    errors.add(formatError(ref.source(), ref.skillId(), ref.fieldPath(),
                            "unknown skill '" + ref.targetSkillId() + "'"));
                }
            }
            if (!errors.isEmpty()) {
                return new SkillLoadOutcome(null, errors);
            }
            List<CompiledSkill> compiled = new ArrayList<>(parsed.size());
            for (ParsedSkill skill : parsed.values()) {
                compiled.add(new CompiledSkill(
                        skill.definition(), skill.selector(), skill.conditions(), skill.actionList()));
            }
            return new SkillLoadOutcome(new SkillCatalog(compiled), List.of());
        } catch (IOException error) {
            errors.add(dirLabel + ": failed to read skills directory: " + safeMessage(error));
            return new SkillLoadOutcome(null, errors);
        }
    }

    /** Parses one YAML document. Visible for tests; production uses {@link #loadDirectory(Path)}. */
    FileParse parseDocument(String fileName, String yaml) {
        Objects.requireNonNull(fileName, "fileName");
        Objects.requireNonNull(yaml, "yaml");
        List<String> errors = new ArrayList<>();
        List<ParsedSkill> skills = new ArrayList<>();
        List<PendingChainRef> chainRefs = new ArrayList<>();

        Object root;
        try {
            root = loadYaml(fileName, yaml);
        } catch (RuntimeException error) {
            errors.add(formatError(fileName, null, null, "invalid YAML: " + safeMessage(error)));
            return new FileParse(List.of(), List.of(), errors);
        }
        if (!(root instanceof Map<?, ?> rootMap)) {
            errors.add(formatError(fileName, null, null, "root must be a YAML mapping"));
            return new FileParse(List.of(), List.of(), errors);
        }
        checkStringKeys(rootMap, fileName, null, "", errors);
        checkUnknownFields(rootMap, ROOT_FIELDS, fileName, null, "", errors);

        Object schemaValue = rootMap.get("schema-version");
        if (schemaValue == null) {
            errors.add(formatError(fileName, null, "schema-version", "required field is missing"));
        } else if (!isIntegral(schemaValue)) {
            errors.add(formatError(fileName, null, "schema-version", "must be an integer"));
        } else if (((Number) schemaValue).longValue() != SUPPORTED_SCHEMA_VERSION) {
            errors.add(formatError(fileName, null, "schema-version",
                    "unsupported schema-version " + schemaValue + " (supported: " + SUPPORTED_SCHEMA_VERSION + ")"));
        }

        Object skillsValue = rootMap.get("skills");
        if (skillsValue == null) {
            errors.add(formatError(fileName, null, "skills", "required field is missing"));
        } else if (!(skillsValue instanceof Map<?, ?> skillsMap)) {
            errors.add(formatError(fileName, null, "skills", "must be a mapping"));
        } else {
            int count = 0;
            for (Map.Entry<?, ?> entry : skillsMap.entrySet()) {
                if (!(entry.getKey() instanceof String skillId)) {
                    errors.add(formatError(fileName, null, "skills", "skill IDs must be strings"));
                    continue;
                }
                if (!SkillDefinition.ID_PATTERN.matcher(skillId).matches()) {
                    errors.add(formatError(fileName, null, "skills",
                            "invalid skill ID '" + skillId + "' (must match " + SkillDefinition.ID_PATTERN.pattern() + ")"));
                    continue;
                }
                if (count >= MAX_SKILLS) {
                    errors.add(formatError(fileName, skillId, "skills",
                            "skill count exceeds maximum of " + MAX_SKILLS));
                    continue;
                }
                count++;
                if (!(entry.getValue() instanceof Map<?, ?> skillMap)) {
                    errors.add(formatError(fileName, skillId, null, "skill definition must be a mapping"));
                    continue;
                }
                ParsedSkill parsed = parseSkill(fileName, skillId, skillMap, errors);
                if (parsed != null) {
                    skills.add(parsed);
                    chainRefs.addAll(parsed.pendingChainRefs());
                }
            }
        }
        return new FileParse(skills, chainRefs, errors);
    }

    private ParsedSkill parseSkill(
            String fileName, String skillId, Map<?, ?> rawSkill, List<String> errors) {
        int errorsBefore = errors.size();
        if (!checkStringKeys(rawSkill, fileName, skillId, "", errors)) {
            return null;
        }
        Map<String, Object> skill = toStringMap(rawSkill);
        checkUnknownFields(skill, SKILL_FIELDS, fileName, skillId, "", errors);

        String trigger = null;
        if (!skill.containsKey("trigger")) {
            errors.add(formatError(fileName, skillId, "trigger", "required field is missing"));
        } else if (!(skill.get("trigger") instanceof String text)) {
            errors.add(formatError(fileName, skillId, "trigger", "must be a string"));
        } else if (!triggers.isRegistered(text)) {
            errors.add(formatError(fileName, skillId, "trigger", "unknown trigger '" + text + "'"));
        } else {
            trigger = text;
        }

        int cooldownTicks = 0;
        boolean cooldownValid = true;
        if (skill.containsKey("cooldown-ticks")) {
            Object value = skill.get("cooldown-ticks");
            if (!isIntegral(value)) {
                errors.add(formatError(fileName, skillId, "cooldown-ticks", "must be an integer"));
                cooldownValid = false;
            } else {
                long ticks = ((Number) value).longValue();
                if (ticks < 0 || ticks > MAX_COOLDOWN_TICKS) {
                    errors.add(formatError(fileName, skillId, "cooldown-ticks",
                            "must be between 0 and " + MAX_COOLDOWN_TICKS));
                    cooldownValid = false;
                } else {
                    cooldownTicks = (int) ticks;
                }
            }
        }

        String targetName = null;
        if (!skill.containsKey("target")) {
            errors.add(formatError(fileName, skillId, "target", "required field is missing"));
        } else if (!(skill.get("target") instanceof String text)) {
            errors.add(formatError(fileName, skillId, "target", "must be a string"));
        } else if (!targets.isRegistered(text)) {
            errors.add(formatError(fileName, skillId, "target", "unknown target selector '" + text + "'"));
        } else {
            targetName = text;
        }

        Map<String, Object> targetOptions = new LinkedHashMap<>();
        boolean optionsValid = true;
        if (skill.containsKey("target-options")) {
            Object value = skill.get("target-options");
            if (!(value instanceof Map<?, ?> rawOptions)) {
                errors.add(formatError(fileName, skillId, "target-options", "must be a mapping"));
                optionsValid = false;
            } else {
                for (Map.Entry<?, ?> entry : rawOptions.entrySet()) {
                    if (!(entry.getKey() instanceof String key)) {
                        errors.add(formatError(fileName, skillId, "target-options", "field names must be strings"));
                        optionsValid = false;
                    } else {
                        targetOptions.put(key, entry.getValue());
                    }
                }
            }
        }

        TargetSelector selector = null;
        if (targetName != null && optionsValid) {
            try {
                selector = targets.parse(targetName, targetOptions, limits);
            } catch (SkillConfigException error) {
                errors.add(formatError(fileName, skillId,
                        childField("target-options", error.field()), error.getMessage()));
            } catch (RuntimeException error) {
                errors.add(formatError(fileName, skillId, "target-options",
                        "failed to parse target selector '" + targetName + "': " + safeMessage(error)));
            }
        }

        List<SkillCondition> parsedConditions = new ArrayList<>();
        boolean conditionsValid = true;
        if (skill.containsKey("conditions")) {
            Object value = skill.get("conditions");
            if (!(value instanceof List<?> list)) {
                errors.add(formatError(fileName, skillId, "conditions", "must be a list"));
                conditionsValid = false;
            } else if (list.size() > MAX_CONDITIONS_PER_SKILL) {
                errors.add(formatError(fileName, skillId, "conditions",
                        "must contain at most " + MAX_CONDITIONS_PER_SKILL + " conditions"));
                conditionsValid = false;
            } else {
                for (int index = 0; index < list.size(); index++) {
                    String base = "conditions[" + index + "]";
                    Map<String, Object> entry = parseTypedEntry(
                            fileName, skillId, base, list.get(index), errors);
                    if (entry == null) {
                        conditionsValid = false;
                        continue;
                    }
                    Object typeValue = entry.get("type");
                    if (typeValue == null) {
                        errors.add(formatError(fileName, skillId, base + ".type", "required field is missing"));
                        conditionsValid = false;
                        continue;
                    }
                    if (!(typeValue instanceof String typeName)) {
                        errors.add(formatError(fileName, skillId, base + ".type", "must be a string"));
                        conditionsValid = false;
                        continue;
                    }
                    if (!conditions.isRegistered(typeName)) {
                        errors.add(formatError(fileName, skillId, base + ".type",
                                "unknown condition type '" + typeName + "'"));
                        conditionsValid = false;
                        continue;
                    }
                    try {
                        parsedConditions.add(conditions.parse(typeName, copyWithout(entry, "type"), limits));
                    } catch (SkillConfigException error) {
                        errors.add(formatError(fileName, skillId,
                                childField(base, error.field()), error.getMessage()));
                        conditionsValid = false;
                    } catch (RuntimeException error) {
                        errors.add(formatError(fileName, skillId, base,
                                "failed to parse condition '" + typeName + "': " + safeMessage(error)));
                        conditionsValid = false;
                    }
                }
            }
        }

        List<SkillAction> parsedActions = new ArrayList<>();
        List<PendingChainRef> pendingChainRefs = new ArrayList<>();
        boolean actionsValid = true;
        if (!skill.containsKey("actions")) {
            errors.add(formatError(fileName, skillId, "actions", "required field is missing"));
            actionsValid = false;
        } else if (!(skill.get("actions") instanceof List<?> list)) {
            errors.add(formatError(fileName, skillId, "actions", "must be a list"));
            actionsValid = false;
        } else if (list.isEmpty()) {
            errors.add(formatError(fileName, skillId, "actions", "must contain at least one action"));
            actionsValid = false;
        } else if (list.size() > limits.maxActionsPerExecution()) {
            errors.add(formatError(fileName, skillId, "actions",
                    "exceeds maximum of " + limits.maxActionsPerExecution() + " actions per execution"));
            actionsValid = false;
        } else {
            for (int index = 0; index < list.size(); index++) {
                String base = "actions[" + index + "]";
                Map<String, Object> entry = parseTypedEntry(
                        fileName, skillId, base, list.get(index), errors);
                if (entry == null) {
                    actionsValid = false;
                    continue;
                }
                Object typeValue = entry.get("type");
                if (typeValue == null) {
                    errors.add(formatError(fileName, skillId, base + ".type", "required field is missing"));
                    actionsValid = false;
                    continue;
                }
                if (!(typeValue instanceof String typeName)) {
                    errors.add(formatError(fileName, skillId, base + ".type", "must be a string"));
                    actionsValid = false;
                    continue;
                }
                if (!actions.isRegistered(typeName)) {
                    errors.add(formatError(fileName, skillId, base + ".type",
                            "unknown action type '" + typeName + "'"));
                    actionsValid = false;
                    continue;
                }
                try {
                    SkillAction action = actions.parse(typeName, copyWithout(entry, "type"), limits);
                    parsedActions.add(action);
                    if (action instanceof ChainAction chain) {
                        pendingChainRefs.add(new PendingChainRef(
                                fileName, skillId, base + ".skill", chain.skillId()));
                    }
                } catch (SkillConfigException error) {
                    errors.add(formatError(fileName, skillId,
                            childField(base, error.field()), error.getMessage()));
                    actionsValid = false;
                } catch (RuntimeException error) {
                    errors.add(formatError(fileName, skillId, base,
                            "failed to parse action '" + typeName + "': " + safeMessage(error)));
                    actionsValid = false;
                }
            }
        }

        boolean valid = errors.size() == errorsBefore
                && trigger != null
                && selector != null
                && cooldownValid
                && conditionsValid
                && actionsValid
                && !parsedActions.isEmpty();
        if (!valid) {
            return null;
        }
        SkillDefinition definition = new SkillDefinition(
                skillId, trigger, cooldownTicks, targetName,
                parsedConditions.size(), parsedActions.size(), fileName);
        return new ParsedSkill(
                definition,
                selector,
                List.copyOf(parsedConditions),
                List.copyOf(parsedActions),
                List.copyOf(pendingChainRefs));
    }

    private Map<String, Object> parseTypedEntry(
            String fileName, String skillId, String base, Object item, List<String> errors) {
        if (!(item instanceof Map<?, ?> raw)) {
            errors.add(formatError(fileName, skillId, base, "must be a mapping"));
            return null;
        }
        if (!checkStringKeys(raw, fileName, skillId, base, errors)) {
            return null;
        }
        return toStringMap(raw);
    }

    private static Object loadYaml(String fileName, String content) {
        if (content.codePointCount(0, content.length()) > MAX_CODE_POINTS) {
            throw new IllegalArgumentException("YAML exceeds the limit of " + MAX_CODE_POINTS + " code points");
        }
        LoadSettings settings = LoadSettings.builder()
                .setLabel(fileName)
                .setAllowDuplicateKeys(false)
                .setCodePointLimit(MAX_CODE_POINTS)
                .setMaxAliasesForCollections(MAX_ALIASES)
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

    private static boolean checkStringKeys(
            Map<?, ?> map, String fileName, String skillId, String base, List<String> errors) {
        boolean ok = true;
        for (Object key : map.keySet()) {
            if (!(key instanceof String)) {
                errors.add(formatError(fileName, skillId,
                        base.isEmpty() ? "" : base, "field names must be strings"));
                ok = false;
            }
        }
        return ok;
    }

    private static void checkUnknownFields(
            Map<?, ?> map, Set<String> allowed, String fileName, String skillId,
            String base, List<String> errors) {
        for (Object key : map.keySet()) {
            if (key instanceof String text && !allowed.contains(text)) {
                errors.add(formatError(fileName, skillId, childField(base, text), "unknown field"));
            }
        }
    }

    private static Map<String, Object> toStringMap(Map<?, ?> map) {
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() instanceof String key) {
                copy.put(key, entry.getValue());
            }
        }
        return copy;
    }

    private static Map<String, Object> copyWithout(Map<String, Object> map, String excluded) {
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            if (!entry.getKey().equals(excluded)) {
                copy.put(entry.getKey(), entry.getValue());
            }
        }
        return copy;
    }

    private static boolean isIntegral(Object value) {
        return value instanceof Integer || value instanceof Long;
    }

    private static String childField(String parent, String child) {
        if (parent == null || parent.isEmpty()) {
            return child == null ? "" : child;
        }
        if (child == null || child.isEmpty()) {
            return parent;
        }
        return parent + "." + child;
    }

    static String formatError(String fileName, String skillId, String field, String message) {
        StringBuilder builder = new StringBuilder(fileName == null ? "<unknown>" : fileName);
        if (skillId != null && !skillId.isEmpty()) {
            builder.append(": skill '").append(skillId).append('\'');
        }
        if (field != null && !field.isEmpty()) {
            builder.append(": ").append(field);
        }
        if (message != null && !message.isEmpty()) {
            builder.append(": ").append(singleLine(message));
        }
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
        return message;
    }

    private static String singleLine(String text) {
        String collapsed = text.replaceAll("\\s+", " ").trim();
        if (collapsed.length() > 500) {
            return collapsed.substring(0, 497) + "...";
        }
        return collapsed;
    }

    record PendingChainRef(String source, String skillId, String fieldPath, String targetSkillId) {
    }

    record ParsedSkill(
            SkillDefinition definition,
            TargetSelector selector,
            List<SkillCondition> conditions,
            List<SkillAction> actionList,
            List<PendingChainRef> pendingChainRefs) {

        ParsedSkill {
            conditions = List.copyOf(conditions);
            actionList = List.copyOf(actionList);
            pendingChainRefs = List.copyOf(pendingChainRefs);
        }
    }

    record FileParse(List<ParsedSkill> skills, List<PendingChainRef> chainRefs, List<String> errors) {
        FileParse {
            skills = List.copyOf(skills);
            chainRefs = List.copyOf(chainRefs);
            errors = List.copyOf(errors);
        }
    }
}
