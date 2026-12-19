package io.github.zuyanh445.nexus.api.skills;

import java.util.Objects;

/**
 * Validation failure raised while parsing a skill definition.
 *
 * <p>{@link #field()} is the field path relative to the parsed object, for
 * example {@code amount} or {@code radius}. The loader prefixes the surrounding
 * path, skill ID and source file.</p>
 */
public final class SkillConfigException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String field;

    public SkillConfigException(String field, String message) {
        super(message);
        this.field = Objects.requireNonNull(field, "field");
    }

    /** Relative field path, or an empty string for an object-level error. */
    public String field() {
        return field;
    }
}
