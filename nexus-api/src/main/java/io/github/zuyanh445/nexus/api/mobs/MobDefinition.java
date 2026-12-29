package io.github.zuyanh445.nexus.api.mobs;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Immutable validated mob definition for schema version 1.
 *
 * <p>The definition contains no Bukkit or Paper objects and uses stable
 * string/enum identifiers only. All required values are validated at
 * construction. {@code displayName} and {@code boss} are optional and may be
 * null. {@code attributes}, {@code equipment} and {@code drops} are never
 * null; absent optional sections use empty maps and {@link DropTable#EMPTY}.
 * Maps are copied into unmodifiable sorted-order maps and the schema is
 * independent from Bukkit enums.</p>
 *
 * @param schemaVersion schema version; must equal {@link #SUPPORTED_SCHEMA_VERSION}
 * @param id lowercase namespaced mob ID
 * @param entityType supported vanilla entity type identifier
 * @param displayName optional bounded plain-text display name
 * @param attributes supported attribute values
 * @param equipment supported slot to vanilla item identifier mapping
 * @param drops bounded weighted drop table; never null
 * @param boss optional two-phase boss configuration; may be null
 */
public record MobDefinition(
        int schemaVersion,
        String id,
        String entityType,
        String displayName,
        Map<MobAttribute, Double> attributes,
        Map<MobEquipmentSlot, String> equipment,
        DropTable drops,
        BossConfig boss) {

    /** Supported mob definition schema version. */
    public static final int SUPPORTED_SCHEMA_VERSION = 1;
    /** Maximum display-name length in Unicode code points. */
    public static final int MAX_DISPLAY_NAME_CODE_POINTS = 64;

    private static final SortedSet<String> SUPPORTED_ENTITY_TYPES = buildSupportedEntityTypes();

    public MobDefinition {
        if (schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            throw new IllegalArgumentException(
                    "schemaVersion must be " + SUPPORTED_SCHEMA_VERSION + ": " + schemaVersion);
        }
        MobIdentifiers.requireNamespacedId("id", id);
        requireSupportedEntityType(entityType);
        if (displayName != null) {
            validateDisplayName(displayName);
        }

        Objects.requireNonNull(attributes, "attributes");
        Map<MobAttribute, Double> attributeCopy = new EnumMap<>(MobAttribute.class);
        for (Map.Entry<MobAttribute, Double> entry : attributes.entrySet()) {
            MobAttribute attribute = Objects.requireNonNull(entry.getKey(), "attribute");
            Double value = Objects.requireNonNull(entry.getValue(), "attribute value");
            if (!attribute.accepts(value)) {
                throw new IllegalArgumentException(
                        "attribute '" + attribute.id() + "' must be finite and between "
                                + attribute.minValue() + " and " + attribute.maxValue());
            }
            attributeCopy.put(attribute, value);
        }
        attributes = Collections.unmodifiableMap(attributeCopy);

        Objects.requireNonNull(equipment, "equipment");
        Map<MobEquipmentSlot, String> equipmentCopy = new EnumMap<>(MobEquipmentSlot.class);
        for (Map.Entry<MobEquipmentSlot, String> entry : equipment.entrySet()) {
            MobEquipmentSlot slot = Objects.requireNonNull(entry.getKey(), "equipment slot");
            String itemId = Objects.requireNonNull(entry.getValue(), "equipment item");
            MobIdentifiers.requireItemId("equipment item", itemId);
            equipmentCopy.put(slot, itemId);
        }
        equipment = Collections.unmodifiableMap(equipmentCopy);

        Objects.requireNonNull(drops, "drops");
    }

    /** Returns the immutable sorted set of supported vanilla entity type identifiers. */
    public static Set<String> supportedEntityTypes() {
        return SUPPORTED_ENTITY_TYPES;
    }

    /** Returns true when the entity type has the vanilla format and is supported. */
    public static boolean isSupportedEntityType(String entityType) {
        return entityType != null
                && MobIdentifiers.isValidEntityTypeId(entityType)
                && SUPPORTED_ENTITY_TYPES.contains(entityType);
    }

    /**
     * Validates that the entity type is a supported vanilla entity identifier.
     *
     * @throws NullPointerException if the value is null
     * @throws IllegalArgumentException if the value is malformed or unsupported
     */
    public static String requireSupportedEntityType(String entityType) {
        Objects.requireNonNull(entityType, "entityType");
        if (!isSupportedEntityType(entityType)) {
            throw new IllegalArgumentException(
                    "unsupported vanilla entity type '" + entityType + "'");
        }
        return entityType;
    }

    /**
     * Validates a schema version 1 display name.
     *
     * <p>Display names must be non-blank plain text of at most
     * {@link #MAX_DISPLAY_NAME_CODE_POINTS} Unicode code points and must not
     * contain ISO control characters or the legacy formatting character
     * {@code §} (U+00A7).</p>
     *
     * @throws NullPointerException if the value is null
     * @throws IllegalArgumentException if the value violates the bounds
     */
    public static String validateDisplayName(String displayName) {
        Objects.requireNonNull(displayName, "displayName");
        if (displayName.isBlank()) {
            throw new IllegalArgumentException("displayName must not be blank");
        }
        if (displayName.codePointCount(0, displayName.length()) > MAX_DISPLAY_NAME_CODE_POINTS) {
            throw new IllegalArgumentException(
                    "displayName must be at most " + MAX_DISPLAY_NAME_CODE_POINTS
                            + " code points");
        }
        for (int index = 0; index < displayName.length(); ) {
            int codePoint = displayName.codePointAt(index);
            if (Character.isISOControl(codePoint) || codePoint == 0x00A7) {
                throw new IllegalArgumentException(
                        "displayName must be plain text without control or formatting characters");
            }
            index += Character.charCount(codePoint);
        }
        return displayName;
    }

    private static SortedSet<String> buildSupportedEntityTypes() {
        TreeSet<String> types = new TreeSet<>();
        String[] keys = {
                "blaze",
                "bogged",
                "breeze",
                "cave_spider",
                "creeper",
                "drowned",
                "elder_guardian",
                "ender_dragon",
                "enderman",
                "endermite",
                "evoker",
                "ghast",
                "guardian",
                "hoglin",
                "husk",
                "magma_cube",
                "phantom",
                "piglin_brute",
                "pillager",
                "ravager",
                "shulker",
                "silverfish",
                "skeleton",
                "slime",
                "spider",
                "stray",
                "vex",
                "vindicator",
                "warden",
                "witch",
                "wither",
                "wither_skeleton",
                "zoglin",
                "zombie",
                "zombified_piglin"
        };
        for (String key : keys) {
            types.add("minecraft:" + key);
        }
        return Collections.unmodifiableSortedSet(types);
    }
}
