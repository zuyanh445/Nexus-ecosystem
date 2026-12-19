package io.github.zuyanh445.nexus.skills.engine;

import java.util.Objects;
import java.util.regex.Pattern;

/** Shared name validation for internal registries. */
final class RegistrySupport {

    static final Pattern TYPE_NAME_PATTERN = Pattern.compile("[A-Z][A-Z0-9_]{0,63}");

    private RegistrySupport() {
    }

    static void validateName(String label, String name) {
        Objects.requireNonNull(name, label);
        if (!TYPE_NAME_PATTERN.matcher(name).matches()) {
            throw new IllegalArgumentException(
                    label + " must match " + TYPE_NAME_PATTERN.pattern() + ": '" + name + "'");
        }
    }
}
