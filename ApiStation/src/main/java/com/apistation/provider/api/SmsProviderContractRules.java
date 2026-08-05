package com.apistation.provider.api;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

final class SmsProviderContractRules {

    private static final Pattern CODE_PATTERN = Pattern.compile("[A-Z0-9][A-Z0-9_-]*");
    private static final Pattern PHONE_PATTERN = Pattern.compile("\\+?[0-9]{4,20}");
    private static final Pattern CURRENCY_PATTERN = Pattern.compile("[A-Z]{3}");

    private SmsProviderContractRules() {
    }

    static String providerCode(String value) {
        return code(value, "providerCode", 64);
    }

    static String code(String value, String field, int maxLength) {
        String normalized = identifier(value, field, maxLength).toUpperCase(Locale.ROOT);
        if (!CODE_PATTERN.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " 格式不正确");
        }
        return normalized;
    }

    static String optionalCode(String value, String field, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return code(value, field, maxLength);
    }

    static String identifier(String value, String field, int maxLength) {
        Objects.requireNonNull(value, field + " 不能为空");
        String normalized = value.trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(field + " 不能为空");
        }
        if (normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " 长度不能超过 " + maxLength);
        }
        if (normalized.codePoints().anyMatch(SmsProviderContractRules::isUnsafeIdentifierCharacter)) {
            throw new IllegalArgumentException(field + " 包含不可见字符");
        }
        return normalized;
    }

    static String phoneNumber(String value) {
        String normalized = identifier(value, "phoneNumber", 21);
        if (!PHONE_PATTERN.matcher(normalized).matches()) {
            throw new IllegalArgumentException("phoneNumber 格式不正确");
        }
        return normalized;
    }

    static String currency(String value) {
        String normalized = identifier(value, "currency", 3).toUpperCase(Locale.ROOT);
        if (!CURRENCY_PATTERN.matcher(normalized).matches()) {
            throw new IllegalArgumentException("currency 必须是三个大写字母");
        }
        return normalized;
    }

    static String sensitiveText(String value, String field, int maxLength) {
        Objects.requireNonNull(value, field + " 不能为空");
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " 不能为空");
        }
        if (value.length() > maxLength) {
            throw new IllegalArgumentException(field + " 长度不能超过 " + maxLength);
        }
        return value;
    }

    static long positive(long value, String field) {
        if (value <= 0) {
            throw new IllegalArgumentException(field + " 必须大于 0");
        }
        return value;
    }

    static int range(int value, String field, int minimum, int maximum) {
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException(field + " 必须在 " + minimum + " 到 " + maximum + " 之间");
        }
        return value;
    }

    static BigDecimal money(BigDecimal value, String field) {
        Objects.requireNonNull(value, field + " 不能为空");
        if (value.signum() < 0) {
            throw new IllegalArgumentException(field + " 不能小于 0");
        }
        if (value.scale() > 4) {
            throw new IllegalArgumentException(field + " 最多保留四位小数");
        }
        return value;
    }

    static Duration positiveDuration(Duration value, String field) {
        if (value != null && (value.isZero() || value.isNegative())) {
            throw new IllegalArgumentException(field + " 必须大于 0");
        }
        return value;
    }

    static Instant after(Instant value, Instant reference, String field, String referenceField) {
        Instant checked = required(value, field);
        if (!checked.isAfter(reference)) {
            throw new IllegalArgumentException(field + " 必须晚于 " + referenceField);
        }
        return checked;
    }

    static <T> T required(T value, String field) {
        return Objects.requireNonNull(value, field + " 不能为空");
    }

    private static boolean isUnsafeIdentifierCharacter(int codePoint) {
        int type = Character.getType(codePoint);
        return Character.isISOControl(codePoint) || type == Character.FORMAT;
    }
}
