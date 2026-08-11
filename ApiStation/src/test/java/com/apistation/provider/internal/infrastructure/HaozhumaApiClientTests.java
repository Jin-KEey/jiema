package com.apistation.provider.internal.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class HaozhumaApiClientTests {

    @Test
    void logsInOnceCachesTokenAndUsesOnlyDocumentedQueryOperations() throws Exception {
        List<URI> requests = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/sms/", exchange -> {
            requests.add(exchange.getRequestURI());
            Map<String, String> query = query(exchange.getRequestURI().getRawQuery());
            String body;
            switch (query.get("api")) {
                case "login" -> body = "{\"code\":0,\"token\":\"token-test\"}";
                case "getPhone" -> body = "{\"code\":0,\"sid\":\"22563\",\"phone\":\"13800138000\"}";
                case "getMessage" -> body = "{\"code\":-1,\"msg\":\"暂未收到短信\"}";
                default -> body = "{\"code\":-1,\"msg\":\"unknown\"}";
            }
            byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) {
                output.write(bytes);
            }
        });
        server.start();
        try {
            ProviderCredentialVault vault = mock(ProviderCredentialVault.class);
            when(vault.providerCode()).thenReturn("HAOZHUMA");
            when(vault.useActiveSecret(any())).thenAnswer(invocation ->
                    ((Function<char[], ?>) invocation.getArgument(0)).apply("demo-user:demo-pass".toCharArray()));
            HaozhumaProviderProperties properties = new HaozhumaProviderProperties(
                    true, HaozhumaProviderProperties.HAOZHUMA_BASE_URI,
                    Duration.ofSeconds(1), Duration.ofSeconds(2), 4096,
                    Duration.ofMinutes(20), "CNY", Duration.ofSeconds(3));
            URI testBase = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/sms/");
            HaozhumaApiClient client = new HaozhumaApiClient(
                    HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build(),
                    new ObjectMapper(), vault, properties, testBase);

            JsonNode number = client.getNumber("22563");
            JsonNode uidNumber = client.getNumber("22563", "uid-22563");
            JsonNode message = client.getMessage("22563", "13800138000");

            assertEquals("13800138000", number.get("phone").asText());
            assertEquals("13800138000", uidNumber.get("phone").asText());
            assertEquals(-1, message.get("code").asInt());
            assertEquals(4, requests.size());
            assertEquals("login", query(requests.get(0).getRawQuery()).get("api"));
            assertEquals("getPhone", query(requests.get(1).getRawQuery()).get("api"));
            assertEquals("getPhone", query(requests.get(2).getRawQuery()).get("api"));
            assertEquals("uid-22563", query(requests.get(2).getRawQuery()).get("uid"));
            assertEquals("getMessage", query(requests.get(3).getRawQuery()).get("api"));
            assertTrue(query(requests.get(1).getRawQuery()).get("token") != null);
            assertEquals("22563", query(requests.get(1).getRawQuery()).get("sid"));
        } finally {
            server.stop(0);
        }
    }

    private static Map<String, String> query(String raw) {
        return java.util.Arrays.stream(raw.split("&"))
                .map(pair -> pair.split("=", 2))
                .collect(java.util.stream.Collectors.toMap(
                        pair -> java.net.URLDecoder.decode(pair[0], java.nio.charset.StandardCharsets.UTF_8),
                        pair -> java.net.URLDecoder.decode(pair.length > 1 ? pair[1] : "",
                                java.nio.charset.StandardCharsets.UTF_8)));
    }
}
