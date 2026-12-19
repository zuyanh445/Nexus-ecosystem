package io.github.zuyanh445.nexus.api.skills;

import java.util.List;
import java.util.Objects;

/**
 * Immutable result of a skill definition reload.
 *
 * @param success true when all files were valid and published
 * @param skillCount number of active skills after this reload operation
 * @param errors validation errors; empty on success
 */
public record SkillLoadResult(boolean success, int skillCount, List<String> errors) {

    public SkillLoadResult {
        if (skillCount < 0) {
            throw new IllegalArgumentException("skillCount must not be negative");
        }
        errors = List.copyOf(Objects.requireNonNull(errors, "errors"));
    }
}
