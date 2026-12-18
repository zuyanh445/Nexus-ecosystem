package io.github.zuyanh445.nexus.common.module;

/** Raised when module metadata has invalid YAML or invalid field values. */
public final class ModuleFormatException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ModuleFormatException(String message) {
        super(message);
    }

    public ModuleFormatException(String message, Throwable cause) {
        super(message, cause);
    }
}
