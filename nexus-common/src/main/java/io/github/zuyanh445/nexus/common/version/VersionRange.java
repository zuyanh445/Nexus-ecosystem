package io.github.zuyanh445.nexus.common.version;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * A bounded compatibility range made of whitespace-separated comparators.
 *
 * <p>Supported comparators are {@code >=}, {@code <=}, {@code >}, {@code <}
 * and {@code =}. A bare version means exact equality. All comparators must
 * match. Examples: {@code >=0.1.0 <0.2.0}, {@code =0.1.0}. Wildcards, caret,
 * tilde, comma lists and OR operators are not supported in M0. Prerelease
 * matching uses plain SemVer precedence and has no special npm-style rules.</p>
 */
public final class VersionRange {

    private final List<Comparator> comparators;

    private VersionRange(List<Comparator> comparators) {
        this.comparators = List.copyOf(comparators);
    }

    /**
     * Parses a compatibility range.
     *
     * @throws IllegalArgumentException if the range is empty or malformed
     */
    public static VersionRange parse(String value) {
        Objects.requireNonNull(value, "value");
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Version range must not be empty");
        }
        String[] tokens = trimmed.split("\\s+");
        List<Comparator> comparators = new ArrayList<>(tokens.length);
        for (String token : tokens) {
            comparators.add(parseComparator(token));
        }
        return new VersionRange(comparators);
    }

    private static Comparator parseComparator(String token) {
        String operator = "=";
        String versionPart = token;
        for (String candidate : List.of(">=", "<=", ">", "<", "=")) {
            if (token.startsWith(candidate)) {
                operator = candidate;
                versionPart = token.substring(candidate.length());
                break;
            }
        }
        if (versionPart.isEmpty()) {
            throw new IllegalArgumentException("Missing version in range comparator: '" + token + "'");
        }
        SemanticVersion version;
        try {
            version = SemanticVersion.parse(versionPart);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException(
                    "Invalid version in range comparator '" + token + "': " + error.getMessage(), error);
        }
        return new Comparator(operator, version);
    }

    /** Returns true when every comparator accepts the candidate version. */
    public boolean matches(SemanticVersion candidate) {
        Objects.requireNonNull(candidate, "candidate");
        for (Comparator comparator : comparators) {
            int comparison = candidate.compareTo(comparator.version());
            boolean accepted = switch (comparator.operator()) {
                case ">=" -> comparison >= 0;
                case "<=" -> comparison <= 0;
                case ">" -> comparison > 0;
                case "<" -> comparison < 0;
                case "=" -> comparison == 0;
                default -> throw new IllegalStateException("Unknown operator: " + comparator.operator());
            };
            if (!accepted) {
                return false;
            }
        }
        return true;
    }

    @Override
    public String toString() {
        return comparators.stream()
                .map(comparator -> (comparator.operator().equals("=") ? "" : comparator.operator())
                        + comparator.version())
                .collect(Collectors.joining(" "));
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof VersionRange that)) {
            return false;
        }
        return comparators.equals(that.comparators);
    }

    @Override
    public int hashCode() {
        return comparators.hashCode();
    }

    private record Comparator(String operator, SemanticVersion version) {
    }
}
