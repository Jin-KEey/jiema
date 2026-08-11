package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.api.SmsProviderFailureType;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/** Strict, bounded HTTP client for the Haozhuma receive-code endpoints. */
final class HaozhumaApiClient {

    static final String PROVIDER_CODE = "HAOZHUMA";

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final ProviderCredentialVault credentialVault;
    private final HaozhumaProviderProperties properties;
    private final URI baseUri;
    private final AtomicReference<String> cachedToken = new AtomicReference<>();

    HaozhumaApiClient(
            ObjectMapper objectMapper,
            ProviderCredentialVault credentialVault,
            HaozhumaProviderProperties properties) {
        this(newHttpClient(properties), objectMapper, credentialVault, properties,
                properties.baseUri(), false);
    }

    HaozhumaApiClient(
            HttpClient httpClient,
            ObjectMapper objectMapper,
            ProviderCredentialVault credentialVault,
            HaozhumaProviderProperties properties,
            URI testBaseUri) {
        this(httpClient, objectMapper, credentialVault, properties, testBaseUri, true);
    }

    JsonNode getNumber(String sid) throws SmsProviderException {
        return getNumber(sid, null);
    }

    JsonNode getNumber(String sid, String uid) throws SmsProviderException {
        LinkedHashMap<String, String> parameters = new LinkedHashMap<>();
        parameters.put("sid", requireSid(sid));
        String normalizedUid = optionalUid(uid);
        if (normalizedUid != null) {
            parameters.put("uid", normalizedUid);
        }
        return execute(Endpoint.GET_PHONE, parameters);
    }

    JsonNode getMessage(String sid, String phone) throws SmsProviderException {
        return execute(Endpoint.GET_MESSAGE, Map.of(
                "sid", requireSid(sid), "phone", requirePhone(phone)));
    }

    JsonNode cancelRecv(String sid, String phone) throws SmsProviderException {
        return execute(Endpoint.CANCEL_RECV, Map.of(
                "sid", requireSid(sid), "phone", requirePhone(phone)));
    }

    void clearToken() {
        cachedToken.set(null);
    }

    private HaozhumaApiClient(
            HttpClient httpClient,
            ObjectMapper objectMapper,
            ProviderCredentialVault credentialVault,
            HaozhumaProviderProperties properties,
            URI baseUri,
            boolean testBaseAllowed) {
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        this.credentialVault = Objects.requireNonNull(credentialVault, "credentialVault must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.baseUri = HaozhumaProviderProperties.validateBaseUri(baseUri, testBaseAllowed);
        if (!PROVIDER_CODE.equals(credentialVault.providerCode())) {
            throw new IllegalStateException("Haozhuma credential provider code does not match adapter");
        }
        this.objectMapper = strictMapper(objectMapper, properties.maxResponseBytes());
        credentialVault.useActiveSecret(Credentials::validate);
    }

    private JsonNode execute(Endpoint endpoint, Map<String, String> parameters)
            throws SmsProviderException {
        try {
            return credentialVault.useActiveSecret(secret -> {
                try {
                    Credentials credentials = Credentials.parse(secret);
                    String token = cachedToken.get();
                    if (token == null) {
                        token = login(credentials);
                        cachedToken.compareAndSet(null, token);
                        token = cachedToken.get();
                    }
                    LinkedHashMap<String, String> requestParameters = new LinkedHashMap<>();
                    requestParameters.put("token", token);
                    requestParameters.putAll(parameters);
                    JsonNode root = executeWithParameters(endpoint, requestParameters, endpoint.sideEffect);
                    if (isAuthenticationFailure(root)) {
                        cachedToken.compareAndSet(token, null);
                        throw failure(SmsProviderFailureType.AUTHENTICATION_FAILED);
                    }
                    return root;
                } catch (SmsProviderException exception) {
                    throw new ProviderCallRuntimeException(exception);
                }
            });
        } catch (ProviderCallRuntimeException exception) {
            throw exception.providerException;
        }
    }

    private String login(Credentials credentials) throws SmsProviderException {
        JsonNode root = executeWithParameters(Endpoint.LOGIN,
                Map.of("user", credentials.username(), "pass", credentials.password()), false);
        if (!success(root)) {
            if (isAuthenticationFailure(root)) {
                throw failure(SmsProviderFailureType.AUTHENTICATION_FAILED);
            }
            throw failure(SmsProviderFailureType.INVALID_RESPONSE);
        }
        String token = text(root.get("token"), 256);
        if (token == null) {
            throw failure(SmsProviderFailureType.INVALID_RESPONSE);
        }
        return token;
    }

    private JsonNode executeWithParameters(
            Endpoint endpoint, Map<String, String> parameters, boolean sideEffect)
            throws SmsProviderException {
        HttpRequest request = HttpRequest.newBuilder(requestUri(endpoint, parameters))
                .GET()
                .timeout(properties.requestTimeout())
                .header("Accept", "application/json")
                .build();
        HttpResponse<InputStream> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (HttpTimeoutException exception) {
            throw failure(sideEffect ? SmsProviderFailureType.OUTCOME_UNKNOWN
                    : SmsProviderFailureType.TIMEOUT);
        } catch (IOException exception) {
            throw failure(sideEffect ? SmsProviderFailureType.OUTCOME_UNKNOWN
                    : SmsProviderFailureType.TEMPORARILY_UNAVAILABLE);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw failure(sideEffect ? SmsProviderFailureType.OUTCOME_UNKNOWN
                    : SmsProviderFailureType.TEMPORARILY_UNAVAILABLE);
        }

        try (InputStream body = response.body()) {
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw failure(httpFailure(response.statusCode(), sideEffect));
            }
            byte[] bytes = body.readNBytes(properties.maxResponseBytes() + 1);
            if (bytes.length > properties.maxResponseBytes()) {
                throw failure(sideEffect ? SmsProviderFailureType.OUTCOME_UNKNOWN
                        : SmsProviderFailureType.INVALID_RESPONSE);
            }
            JsonNode parsed = objectMapper.readTree(bytes);
            if (parsed == null || !parsed.isObject()) {
                throw failure(sideEffect ? SmsProviderFailureType.OUTCOME_UNKNOWN
                        : SmsProviderFailureType.INVALID_RESPONSE);
            }
            return parsed;
        } catch (SmsProviderException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw failure(sideEffect ? SmsProviderFailureType.OUTCOME_UNKNOWN
                    : SmsProviderFailureType.INVALID_RESPONSE);
        }
    }

    private URI requestUri(Endpoint endpoint, Map<String, String> parameters) {
        StringBuilder query = new StringBuilder("api=").append(encode(endpoint.path));
        parameters.forEach((name, value) -> query.append('&')
                .append(name).append('=').append(encode(value)));
        return baseUri.resolve("?" + query);
    }

    private SmsProviderException failure(SmsProviderFailureType type) {
        Duration retryAfter = type == SmsProviderFailureType.TIMEOUT
                || type == SmsProviderFailureType.RATE_LIMITED
                || type == SmsProviderFailureType.TEMPORARILY_UNAVAILABLE
                ? properties.retryAfter() : null;
        return new SmsProviderException(PROVIDER_CODE, type, retryAfter);
    }

    private static SmsProviderFailureType httpFailure(int status, boolean sideEffect) {
        if (status == 401 || status == 403) return SmsProviderFailureType.AUTHENTICATION_FAILED;
        if (status == 429) return sideEffect ? SmsProviderFailureType.OUTCOME_UNKNOWN : SmsProviderFailureType.RATE_LIMITED;
        if (status >= 500) return sideEffect ? SmsProviderFailureType.OUTCOME_UNKNOWN : SmsProviderFailureType.TEMPORARILY_UNAVAILABLE;
        return SmsProviderFailureType.INVALID_REQUEST;
    }

    private static boolean success(JsonNode root) {
        int code = responseCode(root);
        return code == 0 || code == 200;
    }

    static int responseCode(JsonNode root) {
        if (root == null || root.get("code") == null) return Integer.MIN_VALUE;
        String value = root.get("code").asText(null);
        if (value == null) return Integer.MIN_VALUE;
        try { return Integer.parseInt(value.strip()); }
        catch (NumberFormatException ignored) { return Integer.MIN_VALUE; }
    }

    static String text(JsonNode node, int maxLength) {
        if (node == null || node.isNull() || !node.isValueNode()) return null;
        String value = node.asText();
        if (value == null || value.isBlank() || value.length() > maxLength
                || value.codePoints().anyMatch(Character::isISOControl)) return null;
        return value.strip();
    }

    static boolean isAuthenticationFailure(JsonNode root) {
        int code = responseCode(root);
        String msg = text(root == null ? null : root.get("msg"), 256);
        if (code == 401 || code == 403) return true;
        if (msg == null) return false;
        String normalized = msg.toLowerCase(java.util.Locale.ROOT);
        return normalized.contains("token") || normalized.contains("令牌")
                || normalized.contains("登录") || normalized.contains("登陆")
                || normalized.contains("用户名") || normalized.contains("密码");
    }

    private static String requireSid(String value) {
        if (value == null || !value.strip().matches("[1-9][0-9]{0,9}")) {
            throw new IllegalArgumentException("Haozhuma sid must be a positive integer");
        }
        return value.strip();
    }

    private static String requirePhone(String value) {
        if (value == null || !value.strip().matches("\\+?[0-9]{4,20}")) {
            throw new IllegalArgumentException("Haozhuma phone is invalid");
        }
        return value.strip();
    }

    private static String optionalUid(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        if (!normalized.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}")) {
            throw new IllegalArgumentException("Haozhuma uid is invalid");
        }
        return normalized;
    }

    private static HttpClient newHttpClient(HaozhumaProviderProperties properties) {
        return HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    private static ObjectMapper strictMapper(ObjectMapper source, int maxResponseBytes) {
        ObjectMapper mapper = Objects.requireNonNull(source, "objectMapper must not be null").copy();
        mapper.enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        JsonParser.Feature duplicateDetection = StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature();
        mapper.enable(duplicateDetection);
        mapper.getFactory().setStreamReadConstraints(StreamReadConstraints.builder()
                .maxNestingDepth(32).maxNumberLength(128).maxStringLength(maxResponseBytes).build());
        return mapper;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private enum Endpoint {
        LOGIN("login", false), GET_PHONE("getPhone", true), GET_MESSAGE("getMessage", false),
        CANCEL_RECV("cancelRecv", true);

        private final String path;
        private final boolean sideEffect;

        Endpoint(String path, boolean sideEffect) {
            this.path = path;
            this.sideEffect = sideEffect;
        }
    }

    private record Credentials(String username, String password) {
        static Void validate(char[] value) {
            parse(value);
            return null;
        }

        static Credentials parse(char[] value) {
            if (value == null || value.length == 0) throw new IllegalArgumentException("Haozhuma credentials are empty");
            int separator = -1;
            for (int i = 0; i < value.length; i++) {
                if (value[i] == ':') { separator = i; break; }
            }
            if (separator <= 0 || separator == value.length - 1) {
                throw new IllegalArgumentException("Haozhuma credentials must be username:password");
            }
            String username = new String(value, 0, separator).strip();
            String password = new String(value, separator + 1, value.length - separator - 1).strip();
            if (username.isEmpty() || password.isEmpty()
                    || username.length() > 128 || password.length() > 256
                    || username.codePoints().anyMatch(Character::isISOControl)
                    || password.codePoints().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException("Haozhuma credentials are invalid");
            }
            return new Credentials(username, password);
        }
    }

    private static final class ProviderCallRuntimeException extends RuntimeException {
        private final SmsProviderException providerException;
        private ProviderCallRuntimeException(SmsProviderException providerException) {
            super(null, null, false, false);
            this.providerException = providerException;
        }
    }
}
