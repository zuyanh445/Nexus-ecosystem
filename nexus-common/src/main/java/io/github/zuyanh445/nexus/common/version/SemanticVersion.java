package io.github.zuyanh445.nexus.common.version;

import java.math.BigInteger;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Semantic Version 2.0.0 value object.
 *
 * <p>Precedence follows SemVer 2.0.0. Build metadata is kept for formatting but
 * does not affect precedence. Instances are immutable and thread-safe.</p>
 */
public final class SemanticVersion implements Comparable<SemanticVersion> {

    private static final Pattern VERSION_PATTERN = Pattern.compile(
            "^(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)"
                    + "(?:-((?:0|[1-9][0-9]*|[0-9]*[A-Za-z-][0-9A-Za-z-]*)"
                    + "(?:\\.(?:0|[1-9][0-9]*|[0-9]*[A-Za-z-][0-9A-Za-z-]*))*))?"
                    + "(?:\\+([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?$");

    private final BigInteger major;
    private final BigInteger minor;
    private final BigInteger patch;
    private final String preRelease;
    private final String build;
    private final List<String> preReleaseParts;

    private SemanticVersion(BigInteger major, BigInteger minor, BigInteger patch,
                            String preRelease, String build) {
        this.major = major;
        this.minor = minor;
        this.patch = patch;
        this.preRelease = preRelease;
        this.build = build;
        this.preReleaseParts = preRelease == null ? List.of() : List.of(preRelease.split("\\."));
    }

    /**
     * Parses a strict Semantic Version 2.0.0 string.
     *
     * @throws IllegalArgumentException if the value is not a valid version
     */
    public static SemanticVersion parse(String value) {
        Objects.requireNonNull(value, "value");
        Matcher matcher = VERSION_PATTERN.matcher(value);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Invalid semantic version: '" + value + "'");
        }
        return new SemanticVersion(
                new BigInteger(matcher.group(1)),
                new BigInteger(matcher.group(2)),
                new BigInteger(matcher.group(3)),
                matcher.group(4),
                matcher.group(5));
    }

    public BigInteger major() {
        return major;
    }

    public BigInteger minor() {
        return minor;
    }

    public BigInteger patch() {
        return patch;
    }

    public String preRelease() {
        return preRelease;
    }

    public String build() {
        return build;
    }

    @Override
    public int compareTo(SemanticVersion other) {
        Objects.requireNonNull(other, "other");
        int comparison = major.compareTo(other.major);
        if (comparison != 0) {
            return comparison;
        }
        comparison = minor.compareTo(other.minor);
        if (comparison != 0) {
            return comparison;
        }
        comparison = patch.compareTo(other.patch);
        if (comparison != 0) {
            return comparison;
        }
        if (preRelease == null && other.preRelease == null) {
            return 0;
        }
        if (preRelease == null) {
            return 1;
        }
        if (other.preRelease == null) {
            return -1;
        }
        int max = Math.max(preReleaseParts.size(), other.preReleaseParts.size());
        for (int i = 0; i < max; i++) {
            if (i >= preReleaseParts.size()) {
                return -1;
            }
            if (i >= other.preReleaseParts.size()) {
                return 1;
            }
            comparison = compareIdentifier(preReleaseParts.get(i), other.preReleaseParts.get(i));
            if (comparison != 0) {
                return comparison;
            }
        }
        return 0;
    }

    private static int compareIdentifier(String left, String right) {
        boolean leftNumeric = isNumeric(left);
        boolean rightNumeric = isNumeric(right);
        if (leftNumeric && rightNumeric) {
            return new BigInteger(left).compareTo(new BigInteger(right));
        }
        if (leftNumeric) {
            return -1;
        }
        if (rightNumeric) {
            return 1;
        }
        return left.compareTo(right);
    }

    private static boolean isNumeric(String identifier) {
        for (int i = 0; i < identifier.length(); i++) {
            char character = identifier.charAt(i);
            if (character < '0' || character > '9') {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SemanticVersion that)) {
            return false;
        }
        return major.equals(that.major)
                && minor.equals(that.minor)
                && patch.equals(that.patch)
                && Objects.equals(preRelease, that.preRelease)
                && Objects.equals(build, that.build);
    }

    @Override
    public int hashCode() {
        return Objects.hash(major, minor, patch, preRelease, build);
    }

    @Override
    public String toString() {
        StringBuilder result = new StringBuilder()
                .append(major).append('.').append(minor).append('.').append(patch);
        if (preRelease != null) {
            result.append('-').append(preRelease);
        }
        if (build != null) {
            result.append('+').append(build);
        }
        return result.toString();
    }

}
