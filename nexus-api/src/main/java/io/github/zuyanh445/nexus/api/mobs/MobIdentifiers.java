package io.github.zuyanh445.nexus.api.mobs;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Validation helpers and formats for stable NexusMobs identifiers.
 *
 * <p>Mob IDs and drop entry IDs are lowercase namespaced IDs. Entity types
 * and item IDs use the vanilla {@code minecraft} namespace only; no custom
 * namespace is accepted in schema version 1.</p>
 */
public final class MobIdentifiers {

    /** Lowercase namespaced ID pattern used for mob IDs and drop entry IDs. */
    public static final Pattern NAMESPACED_ID =
            Pattern.compile("[a-z][a-z0-9_.-]{0,63}:[a-z][a-z0-9_./-]{0,127}");

    /** Vanilla entity type identifier format used by schema version 1. */
    public static final Pattern ENTITY_TYPE_ID = Pattern.compile("minecraft:[a-z][a-z0-9_]{0,63}");

    /** Supported vanilla item identifier format used by drops and equipment. */
    public static final Pattern ITEM_ID = Pattern.compile("minecraft:[a-z][a-z0-9_]{0,63}");

    private MobIdentifiers() {
    }

    /** Returns true when the value is a lowercase namespaced ID. */
    public static boolean isValidNamespacedId(String value) {
        return value != null && NAMESPACED_ID.matcher(value).matches();
    }

    /** Returns true when the value has the vanilla entity type identifier format. */
    public static boolean isValidEntityTypeId(String value) {
        return value != null && ENTITY_TYPE_ID.matcher(value).matches();
    }

    /** Returns true when the value is a supported vanilla item identifier. */
    public static boolean isValidItemId(String value) {
        return value != null && ITEM_ID.matcher(value).matches();
    }

    /**
     * Validates a lowercase namespaced ID.
     *
     * @throws NullPointerException if the value is null
     * @throws IllegalArgumentException if the value has an invalid format
     */
    public static String requireNamespacedId(String label, String value) {
        Objects.requireNonNull(value, label);
        if (!isValidNamespacedId(value)) {
            throw new IllegalArgumentException(
                    label + " must be a lowercase namespaced ID: '" + value + "'");
        }
        return value;
    }

    /**
     * Validates a vanilla item identifier in the {@code minecraft} namespace.
     *
     * @throws NullPointerException if the value is null
     * @throws IllegalArgumentException if the value has an invalid format
     */
    public static String requireItemId(String label, String value) {
        Objects.requireNonNull(value, label);
        if (!isValidItemId(value)) {
            throw new IllegalArgumentException(
                    label + " must match " + ITEM_ID.pattern() + ": '" + value + "'");
        }
        return value;
    }
}
