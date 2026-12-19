package io.github.zuyanh445.nexus.api.combat;

import java.util.List;

/** Outcome of an all-or-nothing combat profile reload. */
public record ProfileReloadResult(boolean success, int profileCount, List<String> errors) {
    public ProfileReloadResult {
        errors = List.copyOf(errors);
        if (success && !errors.isEmpty()) {
            throw new IllegalArgumentException("successful reload cannot contain errors");
        }
        if (profileCount < 0) {
            throw new IllegalArgumentException("profileCount must not be negative");
        }
    }
}
