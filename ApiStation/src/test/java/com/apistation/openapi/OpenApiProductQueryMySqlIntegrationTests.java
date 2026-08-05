package com.apistation.openapi;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.openapi.internal.application.ApiClientManagementService;
import com.apistation.openapi.internal.application.ApiClientSecretIssueResult;
import com.apistation.openapi.internal.application.CreateApiClientCommand;
import com.apistation.openapi.internal.application.OpenApiRequestCanonicalizer;
import com.apistation.openapi.internal.application.UpdateApiClientIpWhitelistCommand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("dev")
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_OPENAPI_PRODUCT_INTEGRATION_TEST",
        matches = "(?i)true")
class OpenApiProductQueryMySqlIntegrationTests {

    private static final byte[] TEST_KEY = randomKey();
    private static final HexFormat HEX = HexFormat.of();
    private static final String PRODUCTS_PATH = "/open-api/v1/products";

    private final UserRegistrationService registrationService;
    private final ApiClientManagementService managementService;
    private final JdbcTemplate jdbcTemplate;
    private final MockMvc mockMvc;

    @Autowired
    OpenApiProductQueryMySqlIntegrationTests(
            UserRegistrationService registrationService,
            ApiClientManagementService managementService,
            JdbcTemplate jdbcTemplate,
            MockMvc mockMvc) {
        this.registrationService = registrationService;
        this.managementService = managementService;
        this.jdbcTemplate = jdbcTemplate;
        this.mockMvc = mockMvc;
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("apistation.openapi.client-secret-protection.enabled", () -> "true");
        registry.add("apistation.openapi.client-secret-protection.active-encryption-key",
                () -> Base64.getEncoder().encodeToString(TEST_KEY));
        registry.add("apistation.openapi.client-secret-protection.active-key-version",
                () -> "mysql-open-product-test-v1");
        registry.add("apistation.openapi.signature.enabled", () -> "true");
        registry.add("apistation.openapi.signature.allowed-clock-skew", () -> "5m");
        registry.add("apistation.openapi.signature.nonce-retention", () -> "15m");
        registry.add("apistation.provider.mock.flow.enabled", () -> "false");
        registry.add("apistation.order.timeout.enabled", () -> "false");
    }

    @Test
    void realMySqlServesOnlySellableCatalogWithStableMoneyAndCleansFixtures()
            throws Exception {
        Long userId = null;
        String clientId = null;
        String countryCode = null;
        String serviceCode = null;
        String activeSkuCode = null;
        String inactiveSkuCode = null;
        try {
            String suffix = UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
            countryCode = "C" + suffix.substring(0, 7);
            serviceCode = "S" + suffix.substring(7, 19);
            activeSkuCode = "SKU_A_" + suffix;
            inactiveSkuCode = "SKU_I_" + suffix;
            userId = registrationService.register(new RegisterUserCommand(
                    "mysql_prod_" + suffix.substring(0, 16).toLowerCase(Locale.ROOT),
                    "StrongPass123!",
                    "MySQL Open API product gate")).id();
            ApiClientSecretIssueResult created = managementService.create(
                    new CreateApiClientCommand(
                            userId,
                            "MySQL Open API product client",
                            60,
                            null,
                            "127.0.0.1",
                            "mysql-open-product-create"));
            clientId = created.client().clientId();
            managementService.updateIpWhitelist(new UpdateApiClientIpWhitelistCommand(
                    userId,
                    clientId,
                    0,
                    List.of("127.0.0.1"),
                    "real database product gate",
                    "127.0.0.1",
                    "mysql-open-product-whitelist"));

            insertCatalog(countryCode, serviceCode, activeSkuCode, inactiveSkuCode);
            assertEquals(10, jdbcTemplate.queryForObject(
                    "select count(*) from flyway_schema_history where success = 1",
                    Integer.class));

            String query = "countryCode=" + countryCode.toLowerCase(Locale.ROOT)
                    + "&serviceCode=" + serviceCode.toLowerCase(Locale.ROOT)
                    + "&operatorCode=any&currency=cny";
            SignedHeaders listHeaders = sign(clientId, created.clientSecret(), PRODUCTS_PATH, query);
            mockMvc.perform(request(PRODUCTS_PATH, query, listHeaders))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.totalElements").value(1))
                    .andExpect(jsonPath("$.data.items[0].skuCode").value(activeSkuCode))
                    .andExpect(jsonPath("$.data.items[0].salePrice").value("12.3456"))
                    .andExpect(jsonPath("$.data.items[0].currency").value("CNY"))
                    .andExpect(jsonPath("$.data.items[0].availability").value("SELLABLE"))
                    .andExpect(content().string(not(containsString("\"id\""))))
                    .andExpect(content().string(not(containsString("supplier"))));

            String detailPath = PRODUCTS_PATH + "/"
                    + activeSkuCode.toLowerCase(Locale.ROOT);
            SignedHeaders detailHeaders = sign(
                    clientId, created.clientSecret(), detailPath, null);
            mockMvc.perform(request(detailPath, null, detailHeaders))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.skuCode").value(activeSkuCode))
                    .andExpect(jsonPath("$.data.salePrice").value("12.3456"));

            assertEquals(0, jdbcTemplate.queryForObject(
                    "select version from product_sku where sku_code = ?",
                    Integer.class,
                    activeSkuCode));
            assertEquals(1, nonceCount(clientId, listHeaders.nonce()));
            assertEquals(1, nonceCount(clientId, detailHeaders.nonce()));
        } finally {
            cleanup(
                    userId,
                    clientId,
                    countryCode,
                    serviceCode,
                    activeSkuCode,
                    inactiveSkuCode);
        }
        assertClean(userId, clientId, countryCode, serviceCode, activeSkuCode, inactiveSkuCode);
    }

    private void insertCatalog(
            String countryCode,
            String serviceCode,
            String activeSkuCode,
            String inactiveSkuCode) {
        jdbcTemplate.update("""
                insert into product_country (
                    country_code, name_cn, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, 'Gate Country', 0, 'ACTIVE', 0, false, now(3), now(3))
                """, countryCode);
        jdbcTemplate.update("""
                insert into product_service (
                    service_code, service_name, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, 'Gate Service', 0, 'ACTIVE', 0, false, now(3), now(3))
                """, serviceCode);
        Long countryId = jdbcTemplate.queryForObject(
                "select id from product_country where country_code = ?", Long.class, countryCode);
        Long serviceId = jdbcTemplate.queryForObject(
                "select id from product_service where service_code = ?", Long.class, serviceCode);
        jdbcTemplate.update("""
                insert into product_sku (
                    sku_code, country_id, service_id, operator_code, sale_price, currency,
                    validity_seconds, daily_limit_per_user, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, ?, ?, 'ANY', 12.3456, 'CNY', 1200, 4, 1,
                        'ACTIVE', 0, false, now(3), now(3))
                """, activeSkuCode, countryId, serviceId);
        jdbcTemplate.update("""
                insert into product_sku (
                    sku_code, country_id, service_id, operator_code, sale_price, currency,
                    validity_seconds, daily_limit_per_user, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, ?, ?, 'MOBILE', 1.0000, 'CNY', 1200, null, 2,
                        'INACTIVE', 0, false, now(3), now(3))
                """, inactiveSkuCode, countryId, serviceId);
    }

    private void cleanup(
            Long userId,
            String clientId,
            String countryCode,
            String serviceCode,
            String activeSkuCode,
            String inactiveSkuCode) {
        if (clientId != null) {
            jdbcTemplate.update("""
                    delete from biz_idempotency_record
                    where scope = 'OPENAPI_SIGNATURE_NONCE' and owner_id = ?
                    """, clientId);
            jdbcTemplate.update("""
                    delete from api_request_log
                    where api_client_id in (select id from api_client where client_id = ?)
                    """, clientId);
            jdbcTemplate.update("delete from api_client where client_id = ?", clientId);
        }
        if (activeSkuCode != null || inactiveSkuCode != null) {
            jdbcTemplate.update(
                    "delete from product_sku where sku_code in (?, ?)",
                    activeSkuCode,
                    inactiveSkuCode);
        }
        if (serviceCode != null) {
            jdbcTemplate.update("delete from product_service where service_code = ?", serviceCode);
        }
        if (countryCode != null) {
            jdbcTemplate.update("delete from product_country where country_code = ?", countryCode);
        }
        if (userId != null) {
            jdbcTemplate.update("delete from sys_operation_log where operator_id = ?", userId);
            jdbcTemplate.update("delete from sys_login_log where user_id = ?", userId);
            jdbcTemplate.update("delete from sys_user_role where user_id = ?", userId);
            jdbcTemplate.update("delete from sys_user where id = ?", userId);
        }
    }

    private void assertClean(
            Long userId,
            String clientId,
            String countryCode,
            String serviceCode,
            String activeSkuCode,
            String inactiveSkuCode) {
        if (clientId != null) {
            assertEquals(0, jdbcTemplate.queryForObject(
                    "select count(*) from api_client where client_id = ?",
                    Integer.class,
                    clientId));
            assertEquals(0, jdbcTemplate.queryForObject("""
                    select count(*) from biz_idempotency_record
                    where scope = 'OPENAPI_SIGNATURE_NONCE' and owner_id = ?
                    """, Integer.class, clientId));
        }
        if (activeSkuCode != null || inactiveSkuCode != null) {
            assertEquals(0, jdbcTemplate.queryForObject(
                    "select count(*) from product_sku where sku_code in (?, ?)",
                    Integer.class,
                    activeSkuCode,
                    inactiveSkuCode));
        }
        if (serviceCode != null) {
            assertEquals(0, jdbcTemplate.queryForObject(
                    "select count(*) from product_service where service_code = ?",
                    Integer.class,
                    serviceCode));
        }
        if (countryCode != null) {
            assertEquals(0, jdbcTemplate.queryForObject(
                    "select count(*) from product_country where country_code = ?",
                    Integer.class,
                    countryCode));
        }
        if (userId != null) {
            assertEquals(0, jdbcTemplate.queryForObject(
                    "select count(*) from sys_user where id = ?", Integer.class, userId));
        }
    }

    private int nonceCount(String clientId, String nonce) {
        return jdbcTemplate.queryForObject("""
                select count(*) from biz_idempotency_record
                where scope = 'OPENAPI_SIGNATURE_NONCE'
                  and owner_id = ? and idempotency_key = ?
                """, Integer.class, clientId, nonce);
    }

    private static SignedHeaders sign(
            String clientId,
            String secret,
            String path,
            String rawQuery) throws Exception {
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        String nonce = UUID.randomUUID().toString().replace("-", "");
        String canonical = OpenApiRequestCanonicalizer.canonicalize(
                "GET", path, rawQuery, new byte[0], timestamp, nonce, clientId).value();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return new SignedHeaders(
                clientId,
                timestamp,
                nonce,
                HEX.formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8))));
    }

    private static MockHttpServletRequestBuilder request(
            String path,
            String rawQuery,
            SignedHeaders headers) {
        String target = rawQuery == null ? path : path + "?" + rawQuery;
        return get(URI.create(target))
                .with(request -> {
                    request.setRemoteAddr("127.0.0.1");
                    return request;
                })
                .header("X-Api-Client-Id", headers.clientId())
                .header("X-Api-Timestamp", headers.timestamp())
                .header("X-Api-Nonce", headers.nonce())
                .header("X-Api-Signature-Version", OpenApiRequestCanonicalizer.ALGORITHM)
                .header("X-Api-Signature", headers.signature());
    }

    private static byte[] randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return key;
    }

    private record SignedHeaders(
            String clientId,
            String timestamp,
            String nonce,
            String signature) {
    }
}
