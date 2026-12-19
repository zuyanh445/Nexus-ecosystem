package io.github.zuyanh445.nexus.api.combat;

import java.util.Set;
import java.util.regex.Pattern;

/** Stable damage type identifier. Built-ins are uppercase; custom types are namespaced lowercase IDs. */
public record DamageType(String id) {
    private static final Set<String> BUILT_INS = Set.of(
            "PHYSICAL", "FIRE", "ICE", "LIGHTNING", "POISON", "ARCANE", "TRUE");
    private static final Pattern CUSTOM = Pattern.compile("[a-z][a-z0-9_.-]{0,63}:[a-z][a-z0-9_./-]{0,127}");

    public static final DamageType PHYSICAL = new DamageType("PHYSICAL");
    public static final DamageType FIRE = new DamageType("FIRE");
    public static final DamageType ICE = new DamageType("ICE");
    public static final DamageType LIGHTNING = new DamageType("LIGHTNING");
    public static final DamageType POISON = new DamageType("POISON");
    public static final DamageType ARCANE = new DamageType("ARCANE");
    public static final DamageType TRUE = new DamageType("TRUE");

    public DamageType {
        if (id == null || (!BUILT_INS.contains(id) && !CUSTOM.matcher(id).matches())) {
            throw new IllegalArgumentException("damage type must be a built-in name or namespaced ID: " + id);
        }
    }

    public boolean isTrueDamage() {
        return TRUE.equals(this);
    }

    public static Set<DamageType> builtIns() {
        return Set.of(PHYSICAL, FIRE, ICE, LIGHTNING, POISON, ARCANE, TRUE);
    }
}
