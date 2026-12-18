package io.github.zuyanh445.nexus.common.yaml;

/** Raised when a YAML document is malformed or exceeds the safe parser limits. */
public final class YamlFormatException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public YamlFormatException(String message) {
        super(message);
    }

    public YamlFormatException(String message, Throwable cause) {
        super(message, cause);
    }
}
