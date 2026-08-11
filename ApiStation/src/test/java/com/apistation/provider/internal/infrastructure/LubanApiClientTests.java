package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.api.SmsProviderFailureType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LubanApiClientTests {

    private static final String SECRET = "local-test-luban-secret+/?-2026";
    private static final String SECRET_ENV = "APISTATION_PROVIDER_SECRET_LUBAN_ACTIVE";

    private final AtomicReference<StubResponse> response = new AtomicReference<>();
    private final AtomicReference<String> path = new AtomicReference<>();
    private final AtomicReference<String> rawQuery = new AtomicReference<>();
    private HttpServer server;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v2/api/", this::handle);
        server.start();
        response.set(new StubResponse(200, "{\"code\":0,\"msg\":\"\"}", Duration.ZERO));
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void usesOnlyFixedEndpointAndEncodedApiKeyAndParsesObject() throws Exception {
        response.set(new StubResponse(200, "{\"code\":0,\"msg\":\"\",\"balance\":\"96.72\"}", Duration.ZERO));

        JsonNode result = client(Duration.ofSeconds(2), 4096).getBalance();

        assertEquals("96.72", result.path("balance").textValue());
        assertEquals("/v2/api/getBalance", path.get());
        assertEquals("apikey=local-test-luban-secret%2B%2F%3F-2026", rawQuery.get());
        assertFalse(result.toString().contains(SECRET));
    }

    @Test
    void serviceListEncodesParametersWithoutChangingPath() throws Exception {
        client(Duration.ofSeconds(2), 4096).list("United States", "telegram/login", "zh-CN", 2);

        assertEquals("/v2/api/List", path.get());
        assertTrue(rawQuery.get().contains("country=United%20States"));
        assertTrue(rawQuery.get().contains("service=telegram%2Flogin"));
        assertTrue(rawQuery.get().contains("language=zh-CN"));
        assertTrue(rawQuery.get().contains("page=2"));
    }

    @Test
    void serviceListOmitsOptionalBlankServiceFilter() throws Exception {
        client(Duration.ofSeconds(2), 4096).list("USA", "", "en", 1);

        assertEquals("/v2/api/List", path.get());
        assertTrue(rawQuery.get().contains("country=USA"));
        assertFalse(rawQuery.get().contains("service="));
        assertTrue(rawQuery.get().contains("language=en"));
    }

    @Test
    void purchasePollingReleaseAndHistoryUseFrozenPathsAndDocumentedParameters() throws Exception {
        LubanApiClient client = client(Duration.ofSeconds(2), 4096);

        client.getNumber("230698");
        assertEquals("/v2/api/getNumber", path.get());
        assertTrue(rawQuery.get().contains("service_id=230698"));

        client.getSms("REQ 8");
        assertEquals("/v2/api/getSms", path.get());
        assertTrue(rawQuery.get().contains("request_id=REQ%208"));

        client.setStatusRejected("REQ-8");
        assertEquals("/v2/api/setStatus", path.get());
        assertTrue(rawQuery.get().contains("request_id=REQ-8"));
        assertTrue(rawQuery.get().contains("status=reject"));

        client.smsHistory("zh", 3);
        assertEquals("/v2/api/smsHistory", path.get());
        assertTrue(rawQuery.get().contains("language=zh"));
        assertTrue(rawQuery.get().contains("page=3"));
    }

    @Test
    void keywordSmsEndpointsUseDocumentedPathsAndParameters() throws Exception {
        LubanApiClient client = client(Duration.ofSeconds(2), 4096);

        client.getKeywordNumber(null);
        assertEquals("/v2/api/getKeywordNumber", path.get());
        assertFalse(rawQuery.get().contains("phone="));

        client.getKeywordSms("18888888888", "网易 登录");
        assertEquals("/v2/api/getKeywordSms", path.get());
        assertTrue(rawQuery.get().contains("phone=18888888888"));
        assertTrue(rawQuery.get().contains("keyword=%E7%BD%91%E6%98%93%20%E7%99%BB%E5%BD%95"));

        client.delKeywordNumber("18888888888");
        assertEquals("/v2/api/delKeywordNumber", path.get());
        assertTrue(rawQuery.get().contains("phone=18888888888"));

        client.keywordSmsHistory(4);
        assertEquals("/v2/api/keywordSmsHistory", path.get());
        assertTrue(rawQuery.get().contains("page=4"));
    }

    @Test
    void readTimeoutIsRetryableButMutationTimeoutRequiresReconciliation() {
        response.set(new StubResponse(200, "{\"code\":0}", Duration.ofMillis(350)));
        LubanApiClient client = client(Duration.ofMillis(100), 4096);

        SmsProviderException read = assertThrows(SmsProviderException.class, client::getBalance);
        SmsProviderException mutation = assertThrows(
                SmsProviderException.class, () -> client.getNumber("10001"));

        assertEquals(SmsProviderFailureType.TIMEOUT, read.failureType());
        assertEquals(SmsProviderFailureType.OUTCOME_UNKNOWN, mutation.failureType());
        assertFalse(read.getMessage().contains(SECRET));
        assertFalse(mutation.getMessage().contains(SECRET));
    }

    @Test
    void malformedDuplicateAndOversizedResponsesFailClosedBySideEffect() {
        LubanApiClient client = client(Duration.ofSeconds(2), 1024);
        response.set(new StubResponse(200, "{\"code\":0,", Duration.ZERO));
        assertFailure(SmsProviderFailureType.INVALID_RESPONSE, client::getBalance);
        assertFailure(SmsProviderFailureType.OUTCOME_UNKNOWN, () -> client.getNumber("10001"));

        response.set(new StubResponse(200, "{\"code\":0,\"code\":1}", Duration.ZERO));
        assertFailure(SmsProviderFailureType.INVALID_RESPONSE, client::countries);

        response.set(new StubResponse(200, "{\"value\":\"" + "x".repeat(1100) + "\"}", Duration.ZERO));
        assertFailure(SmsProviderFailureType.INVALID_RESPONSE, () -> client.smsHistory("en", 1));
        assertFailure(SmsProviderFailureType.OUTCOME_UNKNOWN, () -> client.setStatusRejected("88"));
    }

    @Test
    void httpStatusMappingIsStableAndRedirectsAreNotFollowed() {
        LubanApiClient client = client(Duration.ofSeconds(2), 4096);
        response.set(new StubResponse(401, "{\"code\":400}", Duration.ZERO));
        assertFailure(SmsProviderFailureType.AUTHENTICATION_FAILED, client::getBalance);

        response.set(new StubResponse(429, "{\"code\":429}", Duration.ZERO));
        assertFailure(SmsProviderFailureType.RATE_LIMITED, client::getBalance);
        assertFailure(SmsProviderFailureType.OUTCOME_UNKNOWN, () -> client.getNumber("10001"));

        response.set(new StubResponse(503, "{\"code\":503}", Duration.ZERO));
        assertFailure(SmsProviderFailureType.TEMPORARILY_UNAVAILABLE, client::countries);
        assertFailure(SmsProviderFailureType.OUTCOME_UNKNOWN, () -> client.setStatusRejected("88"));

        response.set(new StubResponse(302, "", Duration.ZERO));
        assertFailure(SmsProviderFailureType.INVALID_REQUEST, client::getBalance);
    }

    @Test
    void testConstructorRejectsNonLoopbackAndCredentialMismatch() {
        LubanProviderProperties properties = properties(Duration.ofSeconds(2), 4096);
        ProviderCredentialVault wrongVault = vault("OTHER", "APISTATION_PROVIDER_SECRET_OTHER_ACTIVE");

        assertThrows(IllegalArgumentException.class, () -> new LubanApiClient(
                HttpClient.newHttpClient(), new ObjectMapper(), vault(), properties,
                URI.create("https://example.invalid/v2/api/")));
        assertThrows(IllegalStateException.class, () -> new LubanApiClient(
                HttpClient.newHttpClient(), new ObjectMapper(), wrongVault, properties, baseUri()));
    }

    private LubanApiClient client(Duration requestTimeout, int maxResponseBytes) {
        return new LubanApiClient(
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(1))
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build(),
                new ObjectMapper(),
                vault(),
                properties(requestTimeout, maxResponseBytes),
                baseUri());
    }

    private LubanProviderProperties properties(Duration requestTimeout, int maxResponseBytes) {
        return new LubanProviderProperties(
                true,
                Duration.ofSeconds(1),
                requestTimeout,
                maxResponseBytes,
                20,
                Duration.ofMinutes(15),
                "CNY",
                Duration.ofSeconds(3));
    }

    private ProviderCredentialVault vault() {
        return vault("LUBAN", SECRET_ENV);
    }

    private ProviderCredentialVault vault(String providerCode, String environmentVariable) {
        ProviderSecretReference reference = new ProviderSecretReference(
                providerCode, environmentVariable, "v1");
        return new ProviderCredentialVault(
                reference,
                null,
                new SystemEnvironmentProviderSecretResolver(
                        name -> environmentVariable.equals(name) ? SECRET : null));
    }

    private URI baseUri() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v2/api/");
    }

    private void handle(HttpExchange exchange) throws IOException {
        path.set(exchange.getRequestURI().getPath());
        rawQuery.set(exchange.getRequestURI().getRawQuery());
        StubResponse selected = response.get();
        try {
            if (!selected.delay().isZero()) {
                Thread.sleep(selected.delay());
            }
            byte[] bytes = selected.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(selected.status(), bytes.length);
            exchange.getResponseBody().write(bytes);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } finally {
            exchange.close();
        }
    }

    private static void assertFailure(
            SmsProviderFailureType expected,
            ProviderCall call) {
        SmsProviderException exception = assertThrows(SmsProviderException.class, call::execute);
        assertEquals(expected, exception.failureType());
        assertFalse(exception.getMessage().contains(SECRET));
    }

    private record StubResponse(int status, String body, Duration delay) {
    }

    @FunctionalInterface
    private interface ProviderCall {
        void execute() throws SmsProviderException;
    }
}
