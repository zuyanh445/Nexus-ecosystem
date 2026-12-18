package io.github.zuyanh445.nexus.api;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Typed key for a core service.
 *
 * <p>A key has a namespace, a key name and a Java service type. Both name parts
 * must match {@code [a-z][a-z0-9-]{0,63}}. Keys are immutable and safe for use
 * from any thread.</p>
 *
 * @param <T> service type
 */
public final class ServiceKey<T> {

    private static final Pattern NAME_PATTERN = Pattern.compile("[a-z][a-z0-9-]{0,63}");

    private final String namespace;
    private final String key;
    private final Class<T> type;

    private ServiceKey(String namespace, String key, Class<T> type) {
        this.namespace = namespace;
        this.key = key;
        this.type = type;
    }

    /**
     * Creates a service key.
     *
     * @param namespace stable namespace, for example {@code nexus}
     * @param key service name within the namespace
     * @param type service type
     * @param <T> service type
     * @return a validated key
     * @throws NullPointerException if an argument is null
     * @throws IllegalArgumentException if a name part is invalid
     */
    public static <T> ServiceKey<T> of(String namespace, String key, Class<T> type) {
        validateName("namespace", namespace);
        validateName("key", key);
        Objects.requireNonNull(type, "type");
        return new ServiceKey<>(namespace, key, type);
    }

    private static void validateName(String label, String value) {
        Objects.requireNonNull(value, label);
        if (!NAME_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    label + " must match " + NAME_PATTERN.pattern() + ": '" + value + "'");
        }
    }

    /** Returns the namespaced identifier in {@code namespace:key} form. */
    public String id() {
        return namespace + ":" + key;
    }

    public String namespace() {
        return namespace;
    }

    public String key() {
        return key;
    }

    public Class<T> type() {
        return type;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ServiceKey<?> that)) {
            return false;
        }
        return namespace.equals(that.namespace)
                && key.equals(that.key)
                && type.equals(that.type);
    }

    @Override
    public int hashCode() {
        return Objects.hash(namespace, key, type);
    }

    @Override
    public String toString() {
        return id() + " (" + type.getName() + ")";
    }
}
