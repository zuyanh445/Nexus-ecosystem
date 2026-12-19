package io.github.zuyanh445.nexus.api.combat;

import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/** Immutable source attribution. All fields are identifiers, never live server objects. */
public record DamageSource(UUID actorId, UUID entityId, String moduleId) {
    private static final Pattern MODULE_ID = Pattern.compile("[a-z][a-z0-9_.-]{0,63}:[a-z][a-z0-9_./-]{0,127}");

    public DamageSource {
        if (actorId == null && entityId == null && moduleId == null) {
            throw new IllegalArgumentException("damage source must identify an actor, entity or module");
        }
        if (moduleId != null && !MODULE_ID.matcher(moduleId).matches()) {
            throw new IllegalArgumentException("moduleId must be a namespaced ID");
        }
    }

    public static DamageSource entity(UUID entityId) {
        return new DamageSource(Objects.requireNonNull(entityId, "entityId"), entityId, null);
    }

    public static DamageSource module(String moduleId) {
        return new DamageSource(null, null, Objects.requireNonNull(moduleId, "moduleId"));
    }
}
