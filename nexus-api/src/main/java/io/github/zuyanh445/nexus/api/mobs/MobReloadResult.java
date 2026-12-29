package io.github.zuyanh445.nexus.api.mobs;

import java.util.List;
import java.util.Objects;

/**
 * Immutable outcome of an all-or-nothing mob definition reload.
 *
 * @param success true when a new definition snapshot was published
 * @param definitionCount number of definitions active after the attempt; on
 *     failure this is the last-known-good count
 * @param errors validation or I/O errors; empty on success and non-empty on
 *     failure
 */
public record MobReloadResult(boolean success, int definitionCount, List<String> errors) {

    public MobReloadResult {
        if (definitionCount < 0) {
            throw new IllegalArgumentException("definitionCount must not be negative");
        }
        Objects.requireNonNull(errors, "errors");
        errors = List.copyOf(errors);
        if (success && !errors.isEmpty()) {
            throw new IllegalArgumentException("successful reload cannot contain errors");
        }
        if (!success && errors.isEmpty()) {
            throw new IllegalArgumentException("failed reload requires at least one error");
        }
    }
}
