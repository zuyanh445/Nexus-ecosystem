package io.github.zuyanh445.nexus.api.combat;

import java.util.List;
import java.util.Objects;

/**
 * Immutable outcome of an all-or-nothing profile reload.
 *
 * @param success true when a new profile snapshot was published
 * @param profileCount number of profiles active after the attempt; on failure
 *     this is the last-known-good count
 * @param errors validation or I/O errors; empty on success and non-empty on
 *     failure
 */
public record ProfileReloadResult(boolean success, int profileCount, List<String> errors) {

    public ProfileReloadResult {
        if (profileCount < 0) {
            throw new IllegalArgumentException("profileCount must not be negative");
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
