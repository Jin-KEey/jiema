import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/**
 * Java 21 single-file example for ApiStation Customer Open API v1.
 * Client ID and Client Secret are read only from the current process environment.
 */
public final class ApiStationOpenApiExample {

    static final String ALGORITHM = "AS-HMAC-SHA256-V1";

    private static final HexFormat HEX = HexFormat.of();
    private static final SecureRandom RANDOM = new SecureRandom();

    private ApiStationOpenApiExample() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            usage();
            return;
        }
        String clientId = requiredEnvironment("APISTATION_EXAMPLE_CLIENT_ID");
        String secretValue = requiredEnvironment("APISTATION_EXAMPLE_CLIENT_SECRET");
        char[] clientSecret = secretValue.toCharArray();
        try {
            URI baseUri = baseUri(System.getenv().getOrDefault(
                    "APISTATION_EXAMPLE_BASE_URL", "http://localhost:8080"));
            switch (args[0]) {
                case "ping" -> send(baseUri, "GET", "/open-api/v1/ping", null, new byte[0], clientId, clientSecret);
                case "create-order" -> {
                    if (args.length != 3) {
                        throw new IllegalArgumentException(
                                "create-order requires <skuCode> <idempotencyKey>");
                    }
                    byte[] body = ("{\"skuCode\":" + json(args[1])
                            + ",\"idempotencyKey\":" + json(args[2]) + "}")
                            .getBytes(StandardCharsets.UTF_8);
                    send(baseUri, "POST", "/open-api/v1/orders", null, body, clientId, clientSecret);
                }
                default -> throw new IllegalArgumentException("unknown command: " + args[0]);
            }
        } finally {
            Arrays.fill(clientSecret, '\0');
        }
    }

    private static void send(
            URI baseUri,
            String method,
            String rawPath,
            String rawQuery,
            byte[] body,
            String clientId,
            char[] clientSecret) throws Exception {
        long timestamp = Instant.now().getEpochSecond();
        String nonce = nonce();
        String canonical = canonicalRequest(
                method, rawPath, rawQuery, body, timestamp, nonce, clientId);
        String signature = signature(canonical, clientSecret);
        URI requestUri = baseUri.resolve(rawPath + (rawQuery == null ? "" : "?" + rawQuery));
        HttpRequest.Builder builder = HttpRequest.newBuilder(requestUri)
                .header("X-Api-Client-Id", clientId)
                .header("X-Api-Timestamp", Long.toString(timestamp))
                .header("X-Api-Nonce", nonce)
                .header("X-Api-Signature-Version", ALGORITHM)
                .header("X-Api-Signature", signature);
        if ("POST".equals(method)) {
            builder.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body));
        } else {
            builder.GET();
        }
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        System.out.println("HTTP " + response.statusCode());
        System.out.println(response.body());
    }

    static String canonicalRequest(
            String method,
            String rawPath,
            String rawQuery,
            byte[] body,
            long timestamp,
            String nonce,
            String clientId) {
        return String.join("\n",
                ALGORITHM,
                method.toUpperCase(Locale.ROOT),
                rawPath,
                canonicalQuery(rawQuery),
                sha256Hex(body == null ? new byte[0] : body),
                Long.toString(timestamp),
                nonce,
                clientId);
    }

    static String signature(String canonicalRequest, char[] clientSecret) throws Exception {
        ByteBuffer encoded = StandardCharsets.UTF_8.encode(CharBuffer.wrap(clientSecret));
        byte[] key = new byte[encoded.remaining()];
        encoded.get(key);
        if (encoded.hasArray()) {
            Arrays.fill(encoded.array(), (byte) 0);
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return HEX.formatHex(mac.doFinal(canonicalRequest.getBytes(StandardCharsets.UTF_8)));
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    static String canonicalQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return "";
        }
        List<QueryParameter> parameters = new ArrayList<>();
        for (String segment : rawQuery.split("&", -1)) {
            if (segment.isEmpty()) {
                throw new IllegalArgumentException("query contains an empty segment");
            }
            int separator = segment.indexOf('=');
            String name = separator < 0 ? segment : segment.substring(0, separator);
            String value = separator < 0 ? "" : segment.substring(separator + 1);
            if (name.isEmpty()) {
                throw new IllegalArgumentException("query parameter name is empty");
            }
            parameters.add(new QueryParameter(
                    percentEncode(percentDecode(name)),
                    percentEncode(percentDecode(value))));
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
                    throw new IllegalArgumentException("incomplete percent encoding");
                }
                int high = Character.digit(value.charAt(index + 1), 16);
                int low = Character.digit(value.charAt(index + 2), 16);
                if (high < 0 || low < 0) {
                    throw new IllegalArgumentException("invalid percent encoding");
                }
                bytes.write((high << 4) | low);
                index += 3;
            } else {
                if (current > 0x7f || Character.isISOControl(current)) {
                    throw new IllegalArgumentException("raw query must be ASCII");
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
            throw new IllegalArgumentException("query is not valid UTF-8", exception);
        }
    }

    private static String percentEncode(String value) {
        StringBuilder result = new StringBuilder();
        for (byte item : value.getBytes(StandardCharsets.UTF_8)) {
            int unsigned = item & 0xff;
            if (isUnreserved(unsigned)) {
                result.append((char) unsigned);
            } else {
                result.append('%')
                        .append(Character.toUpperCase(Character.forDigit(unsigned >>> 4, 16)))
                        .append(Character.toUpperCase(Character.forDigit(unsigned & 0x0f, 16)));
            }
        }
        return result.toString();
    }

    private static boolean isUnreserved(int value) {
        return value >= 'A' && value <= 'Z'
                || value >= 'a' && value <= 'z'
                || value >= '0' && value <= '9'
                || value == '-' || value == '.' || value == '_' || value == '~';
    }

    private static String sha256Hex(byte[] value) {
        try {
            return HEX.formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static String nonce() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static URI baseUri(String value) {
        URI uri = URI.create(value);
        if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null || uri.getUserInfo() != null
                || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("APISTATION_EXAMPLE_BASE_URL must be an HTTP(S) origin");
        }
        return URI.create(uri.getScheme() + "://" + uri.getRawAuthority() + "/");
    }

    private static String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is required in the current process environment");
        }
        return value;
    }

    private static String json(String value) {
        StringBuilder escaped = new StringBuilder(value.length() + 2).append('"');
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            switch (current) {
                case '"' -> escaped.append("\\\"");
                case '\\' -> escaped.append("\\\\");
                case '\b' -> escaped.append("\\b");
                case '\f' -> escaped.append("\\f");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (current < 0x20) {
                        escaped.append(String.format("\\u%04x", (int) current));
                    } else {
                        escaped.append(current);
                    }
                }
            }
        }
        return escaped.append('"').toString();
    }

    private static void usage() {
        System.out.println("Usage:");
        System.out.println("  java ApiStationOpenApiExample.java ping");
        System.out.println("  java ApiStationOpenApiExample.java create-order <skuCode> <idempotencyKey>");
        System.out.println("Client ID and Client Secret must be provided through the current process environment.");
    }

    private record QueryParameter(String name, String value) {
    }
}
