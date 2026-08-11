package com.apistation.openapi;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest(properties = {
        "springdoc.api-docs.enabled=true",
        "springdoc.swagger-ui.enabled=false",
        "apistation.openapi.signature.enabled=true",
        "apistation.openapi.traffic.rate-limit-enabled=false",
        "apistation.openapi.traffic.request-log-enabled=false"
})
@AutoConfigureMockMvc
class OpenApiDocumentationIntegrationTests {

    private static final Set<String> SECURITY_SCHEMES = Set.of(
            "ApiClientId", "ApiTimestamp", "ApiNonce", "ApiSignatureVersion", "ApiSignature");
    private static final Set<String> STANDARD_ERRORS = Set.of(
            "400", "401", "405", "413", "415", "429", "500", "503");
    private static final Set<String> RATE_HEADERS = Set.of(
            "X-RateLimit-Limit", "X-RateLimit-Remaining", "X-RateLimit-Reset");

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;

    @Autowired
    OpenApiDocumentationIntegrationTests(MockMvc mockMvc, ObjectMapper objectMapper) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
    }

    @Test
    void customerSpecificationMatchesImplementedRoutesSecurityAndTrafficContract() throws Exception {
        String json = mockMvc.perform(get("/v3/api-docs/customer-v1"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andReturn().getResponse().getContentAsString();
        JsonNode document = objectMapper.readTree(json);

        assertEquals("ApiStation Customer Open API", document.path("info").path("title").asText());
        assertEquals("v1", document.path("info").path("version").asText());
        assertEquals(SECURITY_SCHEMES,
                Set.copyOf(document.path("security").path(0).propertyNames()));
        assertEquals(SECURITY_SCHEMES,
                Set.copyOf(document.path("components").path("securitySchemes").propertyNames()));
        assertFalse(document.path("components").path("securitySchemes").propertyNames().stream()
                .anyMatch(name -> name.toLowerCase().contains("secret")));

        Map<String, String> expectedOperations = new LinkedHashMap<>();
        expectedOperations.put("GET /open-api/v1/ping", "pingOpenApi");
        expectedOperations.put("GET /open-api/v1/products", "searchOpenApiProducts");
        expectedOperations.put("GET /open-api/v1/products/{skuCode}", "getOpenApiProduct");
        expectedOperations.put("POST /open-api/v1/orders", "createOpenApiOrder");
        expectedOperations.put("GET /open-api/v1/orders/{orderNo}", "getOpenApiOrder");
        expectedOperations.put("GET /open-api/v1/orders/{orderNo}/messages", "getOpenApiOrderMessages");
        expectedOperations.put("POST /open-api/v1/orders/{orderNo}/cancel", "cancelOpenApiOrder");
        expectedOperations.put("GET /open-api/v1/wallet/balance", "getOpenApiWalletBalance");

        JsonNode paths = document.path("paths");
        assertEquals(expectedOperations.keySet().stream()
                        .map(value -> value.substring(value.indexOf(' ') + 1)).collect(java.util.stream.Collectors.toSet()),
                Set.copyOf(paths.propertyNames()));
        expectedOperations.forEach((route, operationId) -> {
            String method = route.substring(0, route.indexOf(' ')).toLowerCase();
            String path = route.substring(route.indexOf(' ') + 1);
            JsonNode operation = paths.path(path).path(method);
            assertEquals(operationId, operation.path("operationId").asText(), route);
            JsonNode responses = operation.path("responses");
            assertTrue(responses.propertyNames().containsAll(STANDARD_ERRORS), route);
            assertEquals(RATE_HEADERS,
                    Set.copyOf(responses.path("429").path("headers").propertyNames()).stream()
                            .filter(RATE_HEADERS::contains)
                            .collect(java.util.stream.Collectors.toSet()), route);
            assertTrue(responses.path("429").path("headers").has("Retry-After"), route);
            JsonNode success = firstSuccessResponse(responses);
            assertNotNull(success, route);
            assertTrue(success.path("headers").propertyNames().containsAll(RATE_HEADERS), route);
            assertTrue(success.path("content").has("application/json"), route);
            responses.forEach(response -> assertFalse(response.path("content").has("*/*"), route));
        });
    }

    @Test
    void publicSchemasContainOnlyDocumentedFields() throws Exception {
        String json = mockMvc.perform(get("/v3/api-docs/customer-v1"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode schemas = objectMapper.readTree(json).path("components").path("schemas");

        assertProperties(schemas, "OpenApiOrderCreateRequest", Set.of(
                "skuCode", "idempotencyKey", "receptionKeyword"));
        assertProperties(schemas, "OpenApiOrderCancelRequest", Set.of("reason"));
        assertProperties(schemas, "ProductResponse", Set.of(
                "skuCode", "countryCode", "countryName", "serviceCode", "serviceName",
                "operatorCode", "salePrice", "currency", "validitySeconds",
                "dailyLimitPerUser", "availability"));
        assertProperties(schemas, "OrderDetailResponse", Set.of(
                "orderNo", "skuCode", "countryCode", "serviceCode", "serviceName",
                "salePrice", "currency", "status", "allocatedAt", "messageReceivedAt",
                "completedAt", "cancelledAt", "expiresAt", "createdAt", "updatedAt"));
        assertProperties(schemas, "OrderCancellationResponse", Set.of(
                "orderNo", "status", "cancelledAt", "replayed"));
        assertProperties(schemas, "WalletBalanceResponse", Set.of(
                "currency", "availableBalance", "frozenBalance", "totalBalance"));
        assertProperties(schemas, "CustomerSmsMessageView", Set.of(
                "content", "verificationCode", "receivedAt"));
        assertProperties(schemas, "OpenApiErrorResponse", Set.of(
                "success", "code", "message", "data", "errors", "timestamp"));
        JsonNode errorSchema = findSchema(schemas, "OpenApiErrorResponse");
        assertTrue(arrayTextValues(errorSchema.path("required")).contains("data"));
        assertEquals(Set.of("object", "null"),
                arrayTextValues(errorSchema.path("properties").path("data").path("type")));

        Set<String> forbidden = Set.of(
                "id", "userId", "apiClientId", "version", "rateLimitPerMinute",
                "secret", "secretHash", "secretCiphertext", "phoneNumber",
                "phoneNumberCiphertext", "providerCode", "contentCiphertext",
                "verificationCodeCiphertext", "requestHash");
        assertNoForbiddenProperties(schemas, forbidden);
    }

    private static JsonNode firstSuccessResponse(JsonNode responses) {
        return responses.properties().stream()
                .filter(entry -> entry.getKey().matches("2\\d\\d"))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    private static void assertProperties(JsonNode schemas, String suffix, Set<String> expected) {
        JsonNode schema = findSchema(schemas, suffix);
        assertEquals(expected, Set.copyOf(schema.path("properties").propertyNames()), suffix);
    }

    private static JsonNode findSchema(JsonNode schemas, String suffix) {
        JsonNode exact = schemas.get(suffix);
        if (exact != null) {
            return exact;
        }
        return schemas.properties().stream()
                .filter(entry -> entry.getKey().endsWith(suffix))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing schema " + suffix));
    }

    private static Set<String> arrayTextValues(JsonNode node) {
        java.util.Set<String> values = new java.util.LinkedHashSet<>();
        node.forEach(item -> values.add(item.asText()));
        return Set.copyOf(values);
    }

    private static void assertNoForbiddenProperties(JsonNode node, Set<String> forbidden) {
        if (node == null || node.isMissingNode()) {
            return;
        }
        if (node.has("properties")) {
            Set<String> names = Set.copyOf(node.path("properties").propertyNames());
            assertTrue(java.util.Collections.disjoint(names, forbidden),
                    () -> "forbidden documented fields: " + names.stream().filter(forbidden::contains).toList());
        }
        node.properties().forEach(entry -> assertNoForbiddenProperties(entry.getValue(), forbidden));
        if (node.isArray()) {
            node.forEach(child -> assertNoForbiddenProperties(child, forbidden));
        }
    }
}
