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

final class LubanApiClient {

    static final String PROVIDER_CODE = "LUBAN";
    static final URI PRODUCTION_BASE_URI = URI.create("https://lubansms.com/v2/api/");

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final ProviderCredentialVault credentialVault;
    private final LubanProviderProperties properties;
    private final URI baseUri;

    LubanApiClient(
            ObjectMapper objectMapper,
            ProviderCredentialVault credentialVault,
            LubanProviderProperties properties) {
        this(newHttpClient(properties), objectMapper, credentialVault, properties, PRODUCTION_BASE_URI, false);
    }

    LubanApiClient(
            HttpClient httpClient,
            ObjectMapper objectMapper,
            ProviderCredentialVault credentialVault,
            LubanProviderProperties properties,
            URI testBaseUri) {
        this(httpClient, objectMapper, credentialVault, properties, testBaseUri, true);
    }

    JsonNode getBalance() throws SmsProviderException {
        return execute(Endpoint.GET_BALANCE, Map.of());
    }

    JsonNode countries() throws SmsProviderException {
        return execute(Endpoint.COUNTRIES, Map.of());
    }

    JsonNode list(String country, String service, String language, int page) throws SmsProviderException {
        LinkedHashMap<String, String> parameters = new LinkedHashMap<>();
        parameters.put("country", requireParameter(country, "country", 64));
        if (service != null && !service.isBlank()) {
            parameters.put("service", requireParameter(service, "service", 64));
        }
        parameters.put("language", requireParameter(language, "language", 16));
        parameters.put("page", page(page));
        return execute(Endpoint.LIST, parameters);
    }

    JsonNode getNumber(String serviceId) throws SmsProviderException {
        return execute(Endpoint.GET_NUMBER, Map.of(
                "service_id", requireParameter(serviceId, "serviceId", 128)));
    }

    JsonNode getSms(String requestId) throws SmsProviderException {
        return execute(Endpoint.GET_SMS, Map.of(
                "request_id", requireParameter(requestId, "requestId", 128)));
    }

    JsonNode setStatusRejected(String requestId) throws SmsProviderException {
        LinkedHashMap<String, String> parameters = new LinkedHashMap<>();
        parameters.put("request_id", requireParameter(requestId, "requestId", 128));
        parameters.put("status", "reject");
        return execute(Endpoint.SET_STATUS, parameters);
    }

    JsonNode getKeywordNumber(String phone) throws SmsProviderException {
        if (phone == null || phone.isBlank()) {
            return execute(Endpoint.GET_KEYWORD_NUMBER, Map.of());
        }
        return execute(Endpoint.GET_KEYWORD_NUMBER, Map.of(
                "phone", requireParameter(phone, "phone", 21)));
    }

    JsonNode getKeywordSms(String phone, String keyword) throws SmsProviderException {
        LinkedHashMap<String, String> parameters = new LinkedHashMap<>();
        parameters.put("phone", requireParameter(phone, "phone", 21));
        parameters.put("keyword", requireParameter(keyword, "keyword", 128));
        return execute(Endpoint.GET_KEYWORD_SMS, parameters);
    }

    JsonNode delKeywordNumber(String phone) throws SmsProviderException {
        return execute(Endpoint.DEL_KEYWORD_NUMBER, Map.of(
                "phone", requireParameter(phone, "phone", 21)));
    }

    JsonNode keywordSmsHistory(int page) throws SmsProviderException {
        return execute(Endpoint.KEYWORD_SMS_HISTORY, Map.of("page", page(page)));
    }

    JsonNode smsHistory(String language, int page) throws SmsProviderException {
        LinkedHashMap<String, String> parameters = new LinkedHashMap<>();
        parameters.put("language", requireParameter(language, "language", 16));
        parameters.put("page", page(page));
        return execute(Endpoint.SMS_HISTORY, parameters);
    }

    private LubanApiClient(
            HttpClient httpClient,
            ObjectMapper objectMapper,
            ProviderCredentialVault credentialVault,
            LubanProviderProperties properties,
            URI baseUri,
            boolean testBaseAllowed) {
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        this.credentialVault = Objects.requireNonNull(credentialVault, "credentialVault must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.baseUri = validateBaseUri(baseUri, testBaseAllowed);
        if (!PROVIDER_CODE.equals(credentialVault.providerCode())) {
            throw new IllegalStateException("Luban credential provider code does not match adapter");
        }
        this.objectMapper = strictMapper(objectMapper, properties.maxResponseBytes());
    }

    private JsonNode execute(Endpoint endpoint, Map<String, String> parameters)
            throws SmsProviderException {
        try {
            return credentialVault.useActiveSecret(secret -> {
                try {
                    return executeWithSecret(endpoint, parameters, secret);
                } catch (SmsProviderException exception) {
                    throw new ProviderCallRuntimeException(exception);
                }
            });
        } catch (ProviderCallRuntimeException exception) {
            throw exception.providerException;
        }
    }

    private JsonNode executeWithSecret(
            Endpoint endpoint,
            Map<String, String> parameters,
            char[] secret) throws SmsProviderException {
        HttpRequest request = HttpRequest.newBuilder(requestUri(endpoint, parameters, secret))
                .GET()
                .timeout(properties.requestTimeout())
                .header("Accept", "application/json")
                .build();
        HttpResponse<InputStream> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (HttpTimeoutException exception) {
            throw failure(endpoint.sideEffect ? SmsProviderFailureType.OUTCOME_UNKNOWN
                    : SmsProviderFailureType.TIMEOUT);
        } catch (IOException exception) {
            throw failure(endpoint.sideEffect ? SmsProviderFailureType.OUTCOME_UNKNOWN
                    : SmsProviderFailureType.TEMPORARILY_UNAVAILABLE);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw failure(endpoint.sideEffect ? SmsProviderFailureType.OUTCOME_UNKNOWN
                    : SmsProviderFailureType.TEMPORARILY_UNAVAILABLE);
        }

        try (InputStream body = response.body()) {
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw failure(httpFailure(response.statusCode(), endpoint.sideEffect));
            }
            byte[] bytes = body.readNBytes(properties.maxResponseBytes() + 1);
            if (bytes.length > properties.maxResponseBytes()) {
                throw failure(endpoint.sideEffect
                        ? SmsProviderFailureType.OUTCOME_UNKNOWN
                        : SmsProviderFailureType.INVALID_RESPONSE);
            }
            JsonNode parsed = objectMapper.readTree(bytes);
            if (parsed == null || !parsed.isObject()) {
                throw failure(endpoint.sideEffect
                        ? SmsProviderFailureType.OUTCOME_UNKNOWN
                        : SmsProviderFailureType.INVALID_RESPONSE);
            }
            return parsed;
        } catch (SmsProviderException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw failure(endpoint.sideEffect
                    ? SmsProviderFailureType.OUTCOME_UNKNOWN
                    : SmsProviderFailureType.INVALID_RESPONSE);
        }
    }

    private URI requestUri(Endpoint endpoint, Map<String, String> parameters, char[] secret) {
        StringBuilder query = new StringBuilder("apikey=").append(encode(new String(secret)));
        parameters.forEach((name, value) -> query.append('&')
                .append(name)
                .append('=')
                .append(encode(value)));
        return baseUri.resolve(endpoint.path + "?" + query);
    }

    private SmsProviderException failure(SmsProviderFailureType type) {
        Duration retryAfter = type == SmsProviderFailureType.TIMEOUT
                || type == SmsProviderFailureType.RATE_LIMITED
                || type == SmsProviderFailureType.TEMPORARILY_UNAVAILABLE
                ? properties.retryAfter()
                : null;
        return new SmsProviderException(PROVIDER_CODE, type, retryAfter);
    }

    private static SmsProviderFailureType httpFailure(int status, boolean sideEffect) {
        if (status == 401 || status == 403) {
            return SmsProviderFailureType.AUTHENTICATION_FAILED;
        }
        if (status == 429) {
            return sideEffect ? SmsProviderFailureType.OUTCOME_UNKNOWN : SmsProviderFailureType.RATE_LIMITED;
        }
        if (status >= 500) {
            return sideEffect
                    ? SmsProviderFailureType.OUTCOME_UNKNOWN
                    : SmsProviderFailureType.TEMPORARILY_UNAVAILABLE;
        }
        return SmsProviderFailureType.INVALID_REQUEST;
    }

    private static HttpClient newHttpClient(LubanProviderProperties properties) {
        Objects.requireNonNull(properties, "properties must not be null");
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
                .maxNestingDepth(32)
                .maxNumberLength(128)
                .maxStringLength(maxResponseBytes)
                .build());
        return mapper;
    }

    private static URI validateBaseUri(URI value, boolean testBaseAllowed) {
        Objects.requireNonNull(value, "baseUri must not be null");
        if (!testBaseAllowed) {
            if (!PRODUCTION_BASE_URI.equals(value)) {
                throw new IllegalArgumentException("Luban production base URI is fixed");
            }
            return value;
        }
        String host = value.getHost();
        boolean loopback = "127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host)
                || "::1".equals(host) || "0:0:0:0:0:0:0:1".equals(host);
        if (!loopback || !"http".equalsIgnoreCase(value.getScheme())
                || value.getRawQuery() != null || !value.getPath().endsWith("/")) {
            throw new IllegalArgumentException("Luban test base URI must be loopback HTTP with a trailing slash");
        }
        return value;
    }

    private static String requireParameter(String value, String name, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        String normalized = value.strip();
        if (normalized.length() > maxLength || normalized.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return normalized;
    }

    private static String page(int value) {
        if (value < 1 || value > 1000) {
            throw new IllegalArgumentException("page must be between 1 and 1000");
        }
        return Integer.toString(value);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private enum Endpoint {
        GET_BALANCE("getBalance", false),
        COUNTRIES("countries", false),
        LIST("List", false),
        GET_NUMBER("getNumber", true),
        GET_SMS("getSms", false),
        SET_STATUS("setStatus", true),
        SMS_HISTORY("smsHistory", false),
        GET_KEYWORD_NUMBER("getKeywordNumber", true),
        GET_KEYWORD_SMS("getKeywordSms", false),
        DEL_KEYWORD_NUMBER("delKeywordNumber", true),
        KEYWORD_SMS_HISTORY("keywordSmsHistory", false);

        private final String path;
        private final boolean sideEffect;

        Endpoint(String path, boolean sideEffect) {
            this.path = path;
            this.sideEffect = sideEffect;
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
