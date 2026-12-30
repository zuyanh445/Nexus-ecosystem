package io.github.zuyanh445.nexus.mobs.config;

import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** Immutable outcome of loading a mobs directory. */
public record MobLoadOutcome(Map<String, MobDefinition> definitions, List<String> errors) {

    public MobLoadOutcome {
        Objects.requireNonNull(errors, "errors");
        errors = List.copyOf(errors);
        if (definitions == null && errors.isEmpty()) {
            throw new IllegalArgumentException("failed mob definition load requires at least one error");
        }
        if (definitions != null) {
            definitions = Collections.unmodifiableMap(new TreeMap<>(definitions));
        }
    }

    /** True when a complete candidate catalog was produced without errors. */
    public boolean success() {
        return errors.isEmpty() && definitions != null;
    }
}
