package com.apistation.risk.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.risk.api.RiskErrorCode;
import com.apistation.risk.api.RiskRuleScope;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

final class RiskSubjectHasher {

    private static final HexFormat HEX = HexFormat.of();

    private RiskSubjectHasher() {
    }

    static String hash(String value) {
        try {
            return "sha256:" + HEX.formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    static String hashSubject(RiskRuleScope scope, String normalizedSubject) {
        return hash(scope.name() + ":" + normalizedSubject);
    }

    static String normalizeBlacklistTarget(RiskRuleScope scope, String value) {
        if (scope == null || scope == RiskRuleScope.PRODUCT) {
            throw invalid();
        }
        if (scope == RiskRuleScope.GLOBAL) {
            if (value != null && !value.isBlank()) {
                throw invalid();
            }
            return null;
        }
        if (value == null || value.isBlank()) {
            throw invalid();
        }
        String normalized = value.strip();
        return switch (scope) {
            case USER, API_CLIENT -> normalizePositiveId(normalized);
            case IP -> normalizeIp(normalized);
            case GLOBAL, PRODUCT -> throw invalid();
        };
    }

    static String normalizeRuntimeSubject(RiskRuleScope scope, String value) {
        if (scope == RiskRuleScope.GLOBAL) {
            return "GLOBAL";
        }
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return switch (scope) {
                case USER, API_CLIENT -> normalizePositiveId(value);
                case IP -> normalizeIp(value);
                case GLOBAL -> "GLOBAL";
                case PRODUCT -> null;
            };
        } catch (BusinessException exception) {
            return null;
        }
    }

    private static String normalizePositiveId(String value) {
        if (!value.matches("[0-9]{1,19}")) {
            throw invalid();
        }
        try {
            long id = Long.parseLong(value);
            if (id <= 0) {
                throw invalid();
            }
            return Long.toString(id);
        } catch (NumberFormatException exception) {
            throw invalid();
        }
    }

    private static String normalizeIp(String value) {
        if (value.length() > 64 || !value.matches("[0-9A-Fa-f:.]+")) {
            throw invalid();
        }
        if (value.indexOf(':') >= 0) {
            try {
                InetAddress address = InetAddress.getByName(value);
                if (!(address instanceof Inet6Address)) {
                    throw invalid();
                }
                return address.getHostAddress().toLowerCase(java.util.Locale.ROOT);
            } catch (UnknownHostException exception) {
                throw invalid();
            }
        }
        String[] parts = value.split("\\.", -1);
        if (parts.length != 4) {
            throw invalid();
        }
        StringBuilder result = new StringBuilder();
        for (int index = 0; index < parts.length; index++) {
            String part = parts[index];
            if (part.isEmpty() || part.length() > 3 || !part.matches("[0-9]+")) {
                throw invalid();
            }
            int octet = Integer.parseInt(part);
            if (octet > 255) {
                throw invalid();
            }
            if (index > 0) {
                result.append('.');
            }
            result.append(octet);
        }
        return result.toString();
    }

    private static BusinessException invalid() {
        return new BusinessException(RiskErrorCode.INVALID_BLACKLIST_REQUEST);
    }
}
