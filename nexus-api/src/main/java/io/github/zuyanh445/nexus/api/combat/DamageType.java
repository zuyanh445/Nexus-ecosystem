package io.github.zuyanh445.nexus.api.combat;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Stable damage type identifier.
 *
 * <p>Built-in IDs are the fixed uppercase names {@code PHYSICAL}, {@code FIRE},
 * {@code ICE}, {@code LIGHTNING}, {@code POISON}, {@code ARCANE} and
 * {@code TRUE}. Custom IDs use a lowercase namespaced form such as
 * {@code example:void}. Built-in types are always supported; custom types
 * must be registered through {@link CombatApi#registerDamageType}. Duplicate
 * IDs are rejected by the registry.</p>
 *
 * @param id stable damage type identifier
 */
public record DamageType(String id) {

    private static final Pattern CUSTOM_ID =
            Pattern.compile("[a-z][a-z0-9_.-]{0,63}:[a-z][a-z0-9_./-]{0,127}");
    private static final Set<String> BUILT_IN_IDS = Set.of(
            "PHYSICAL", "FIRE", "ICE", "LIGHTNING", "POISON", "ARCANE", "TRUE");

    public static final DamageType PHYSICAL = new DamageType("PHYSICAL");
    public static final DamageType FIRE = new DamageType("FIRE");
    public static final DamageType ICE = new DamageType("ICE");
    public static final DamageType LIGHTNING = new DamageType("LIGHTNING");
    public static final DamageType POISON = new DamageType("POISON");
    public static final DamageType ARCANE = new DamageType("ARCANE");
    public static final DamageType TRUE = new DamageType("TRUE");

    private static final List<DamageType> BUILT_INS = List.of(
            PHYSICAL, FIRE, ICE, LIGHTNING, POISON, ARCANE, TRUE);

    public DamageType {
        Objects.requireNonNull(id, "id");
        if (!BUILT_IN_IDS.contains(id) && !CUSTOM_ID.matcher(id).matches()) {
            throw new IllegalArgumentException(
                    "damage type id must be a built-in name or lowercase namespaced ID: '" + id + "'");
        }
    }

    /** Returns true for the built-in {@code TRUE} damage type. */
    public boolean isTrueDamage() {
        return "TRUE".equals(id);
    }

    /** True when this type is one of the fixed built-in types. */
    public boolean isBuiltIn() {
        return BUILT_IN_IDS.contains(id);
    }

    /** Immutable built-in damage types in stable declaration order. */
    public static List<DamageType> builtIns() {
        return BUILT_INS;
    }

    @Override
    public String toString() {
        return id;
    }
}
