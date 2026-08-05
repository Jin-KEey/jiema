package com.apistation.openapi.internal.application;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

public final class OpenApiRequestCanonicalizer {

    public static final String ALGORITHM = "AS-HMAC-SHA256-V1";

    private static final HexFormat HEX = HexFormat.of();

    private OpenApiRequestCanonicalizer() {
    }

    public static CanonicalOpenApiRequest canonicalize(
            String method,
            String rawPath,
            String rawQuery,
            byte[] body,
            String timestamp,
            String nonce,
            String clientId) {
        String normalizedMethod = requireMethod(method);
        String normalizedPath = requirePath(rawPath);
        String canonicalQuery = canonicalQuery(rawQuery);
        String bodyHash = sha256Hex(body == null ? new byte[0] : body);
        String value = String.join("\n",
                ALGORITHM,
                normalizedMethod,
                normalizedPath,
                canonicalQuery,
                bodyHash,
                requireSingleLine(timestamp, 32),
                requireSingleLine(nonce, 128),
                requireSingleLine(clientId, 64));
        return new CanonicalOpenApiRequest(
                value,
                sha256Hex(value.getBytes(StandardCharsets.UTF_8)));
    }

    private static String requireMethod(String method) {
        String value = requireSingleLine(method, 16);
        if (!value.matches("[A-Za-z]+")) {
            throw malformed();
        }
        return value.toUpperCase(Locale.ROOT);
    }

    private static String requirePath(String rawPath) {
        String value = requireSingleLine(rawPath, 512);
        if (!value.startsWith("/open-api/") || value.indexOf('\\') >= 0) {
            throw malformed();
        }
        try {
            URI uri = URI.create(value);
            if (uri.isAbsolute() || uri.getRawAuthority() != null || uri.getRawQuery() != null
                    || uri.getRawFragment() != null || !value.equals(uri.getRawPath())) {
                throw malformed();
            }
        } catch (IllegalArgumentException exception) {
            throw malformed();
        }
        return value;
    }

    private static String canonicalQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return "";
        }
        if (rawQuery.length() > 4096) {
            throw malformed();
        }
        List<QueryParameter> parameters = new ArrayList<>();
        for (String segment : rawQuery.split("&", -1)) {
            if (segment.isEmpty()) {
                throw malformed();
            }
            int separator = segment.indexOf('=');
            String rawName = separator < 0 ? segment : segment.substring(0, separator);
            String rawValue = separator < 0 ? "" : segment.substring(separator + 1);
            if (rawName.isEmpty()) {
                throw malformed();
            }
            parameters.add(new QueryParameter(
                    percentEncode(percentDecode(rawName)),
                    percentEncode(percentDecode(rawValue))));
        }
        parameters.sort(Comparator.comparing(QueryParameter::name)
                .thenComparing(QueryParameter::value));
        return parameters.stream()
                .map(parameter -> parameter.name() + "=" + parameter.value())
                .reduce((left, right) -> left + "&" + right)
                .orElse("");
    }

    private static String percentDecode(String value) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(value.length());
        for (int index = 0; index < value.length();) {
            char current = value.charAt(index);
            if (current == '%') {
                if (index + 2 >= value.length()) {
                    throw malformed();
                }
                int high = Character.digit(value.charAt(index + 1), 16);
                int low = Character.digit(value.charAt(index + 2), 16);
                if (high < 0 || low < 0) {
                    throw malformed();
                }
                bytes.write((high << 4) | low);
                index += 3;
            } else {
                if (current > 0x7f || Character.isISOControl(current)) {
                    throw malformed();
                }
                bytes.write((byte) current);
                index++;
            }
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes.toByteArray()))
                    .toString();
        } catch (CharacterCodingException exception) {
            throw malformed();
        }
    }

    private static String percentEncode(String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        StringBuilder encoded = new StringBuilder(bytes.length * 3);
        for (byte item : bytes) {
            int unsigned = item & 0xff;
            if (isUnreserved(unsigned)) {
                encoded.append((char) unsigned);
            } else {
                encoded.append('%');
                encoded.append(Character.toUpperCase(Character.forDigit(unsigned >>> 4, 16)));
                encoded.append(Character.toUpperCase(Character.forDigit(unsigned & 0x0f, 16)));
            }
        }
        return encoded.toString();
    }

    private static boolean isUnreserved(int value) {
        return value >= 'A' && value <= 'Z'
                || value >= 'a' && value <= 'z'
                || value >= '0' && value <= '9'
                || value == '-' || value == '.' || value == '_' || value == '~';
    }

    private static String requireSingleLine(String value, int maximumLength) {
        if (value == null || value.isEmpty() || value.length() > maximumLength) {
            throw malformed();
        }
        for (int index = 0; index < value.length(); index++) {
            if (Character.isISOControl(value.charAt(index))) {
                throw malformed();
            }
        }
        return value;
    }

    private static String sha256Hex(byte[] value) {
        try {
            return HEX.formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static IllegalArgumentException malformed() {
        return new IllegalArgumentException("Open API request cannot be canonicalized");
    }

    private record QueryParameter(String name, String value) {
    }
}
