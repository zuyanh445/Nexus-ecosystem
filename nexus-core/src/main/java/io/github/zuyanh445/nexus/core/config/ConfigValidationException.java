package io.github.zuyanh445.nexus.core.config;

import java.util.List;
import java.util.Objects;

/** Raised when configuration fails strict validation. */
public final class ConfigValidationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient List<String> errors;

    public ConfigValidationException(List<String> errors) {
        super("Invalid configuration: " + String.join("; ", Objects.requireNonNull(errors, "errors")));
        this.errors = List.copyOf(errors);
    }

    public List<String> errors() {
        return errors;
    }
}
