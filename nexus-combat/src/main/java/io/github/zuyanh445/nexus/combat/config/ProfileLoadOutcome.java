package io.github.zuyanh445.nexus.combat.config;

import io.github.zuyanh445.nexus.api.combat.DamageProfile;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** Immutable outcome of loading a profiles directory. */
public record ProfileLoadOutcome(Map<String, DamageProfile> profiles, List<String> errors) {

    public ProfileLoadOutcome {
        Objects.requireNonNull(errors, "errors");
        errors = List.copyOf(errors);
        if (profiles == null && errors.isEmpty()) {
            throw new IllegalArgumentException("failed profile load requires at least one error");
        }
        if (profiles != null) {
            profiles = Collections.unmodifiableMap(new TreeMap<>(profiles));
        }
    }

    /** True when a complete candidate snapshot was produced without errors. */
    public boolean success() {
        return errors.isEmpty() && profiles != null;
    }
}
