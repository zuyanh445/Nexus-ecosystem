package io.github.zuyanh445.nexus.skills.config;

import io.github.zuyanh445.nexus.api.skills.SkillConfigException;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Strict typed field accessors for parsed skill configuration maps. */
final class ConfigFields {

    static final Pattern PARTICLE_PATTERN = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,63}");
    static final Pattern KEY_PATTERN = Pattern.compile("(?:[a-z0-9_.-]+:)?[a-z0-9_./-]{1,120}");

    private ConfigFields() {
    }

    static void allowOnly(Map<String, Object> config, Set<String> allowed) {
        for (String key : config.keySet()) {
            if (!allowed.contains(key)) {
                throw new SkillConfigException(key, "unknown field");
            }
        }
    }

    static String requireString(Map<String, Object> config, String field, int maxLength) {
        if (!config.containsKey(field)) {
            throw new SkillConfigException(field, "required field is missing");
        }
        Object value = config.get(field);
        if (!(value instanceof String text)) {
            throw new SkillConfigException(field, "must be a string");
        }
        return validateString(text, field, maxLength);
    }

    static String validateString(String text, String field, int maxLength) {
        if (text.isBlank()) {
            throw new SkillConfigException(field, "must not be blank");
        }
        if (text.length() > maxLength) {
            throw new SkillConfigException(field, "must be at most " + maxLength + " characters");
        }
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (character < 0x20 || character == 0x7f) {
                throw new SkillConfigException(field, "must not contain control characters");
            }
        }
        return text;
    }

    static double requireNumber(Map<String, Object> config, String field, double min, double max) {
        if (!config.containsKey(field)) {
            throw new SkillConfigException(field, "required field is missing");
        }
        return toNumber(config.get(field), field, min, max);
    }

    static double optionalNumber(Map<String, Object> config, String field, double defaultValue,
                                 double min, double max) {
        if (!config.containsKey(field)) {
            return defaultValue;
        }
        return toNumber(config.get(field), field, min, max);
    }

    static int requireInt(Map<String, Object> config, String field, int min, int max) {
        if (!config.containsKey(field)) {
            throw new SkillConfigException(field, "required field is missing");
        }
        return toInt(config.get(field), field, min, max);
    }

    static int optionalInt(Map<String, Object> config, String field, int defaultValue, int min, int max) {
        if (!config.containsKey(field)) {
            return defaultValue;
        }
        return toInt(config.get(field), field, min, max);
    }

    static void requireKeyPattern(String value, String field) {
        if (!KEY_PATTERN.matcher(value).matches()) {
            throw new SkillConfigException(field, "must be a valid resource key (for example 'speed' or 'minecraft:speed')");
        }
    }

    static String formatRange(double min, double max) {
        return "must be between " + formatNumber(min) + " and " + formatNumber(max);
    }

    private static String formatNumber(double value) {
        if (value == Math.rint(value) && Math.abs(value) < Long.MAX_VALUE) {
            return Long.toString((long) value);
        }
        return Double.toString(value);
    }

    private static double toNumber(Object value, String field, double min, double max) {
        if (!(value instanceof Number number)) {
            throw new SkillConfigException(field, "must be a number");
        }
        double converted = number.doubleValue();
        if (!Double.isFinite(converted)) {
            throw new SkillConfigException(field, "must be a finite number");
        }
        if (converted < min || converted > max) {
            throw new SkillConfigException(field, formatRange(min, max));
        }
        return converted;
    }

    private static int toInt(Object value, String field, int min, int max) {
        int converted;
        if (value instanceof Integer integer) {
            converted = integer;
        } else if (value instanceof Long longValue
                && longValue >= Integer.MIN_VALUE && longValue <= Integer.MAX_VALUE) {
            converted = longValue.intValue();
        } else {
            throw new SkillConfigException(field, "must be an integer");
        }
        if (converted < min || converted > max) {
            throw new SkillConfigException(field, "must be between " + min + " and " + max);
        }
        return converted;
    }
}
