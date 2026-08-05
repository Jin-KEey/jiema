package com.apistation.openapi;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.openapi.internal.application.ApiClientManagementService;
import com.apistation.openapi.internal.application.ApiClientSecretIssueResult;
import com.apistation.openapi.internal.application.CreateApiClientCommand;
import com.apistation.openapi.internal.application.OpenApiRequestCanonicalizer;
import com.apistation.openapi.internal.application.UpdateApiClientIpWhitelistCommand;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest(properties = {
        "apistation.openapi.signature.enabled=true",
        "apistation.openapi.signature.allowed-clock-skew=5m",
        "apistation.openapi.signature.nonce-retention=15m"
})
@AutoConfigureMockMvc
@Sql(
        scripts = {
                "/sql/openapi-client-cleanup.sql",
                "/sql/auth-registration-schema.sql",
                "/sql/product-country-schema.sql",
                "/sql/openapi-client-schema.sql"
        },
        executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
@Sql(
        scripts = "/sql/openapi-client-cleanup.sql",
        executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class OpenApiProductQueryIntegrationTests {

    private static final HexFormat HEX = HexFormat.of();
    private static final String PRODUCTS_PATH = "/open-api/v1/products";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;
    private final UserRegistrationService registrationService;
    private final ApiClientManagementService managementService;

    @Autowired
    OpenApiProductQueryIntegrationTests(
            MockMvc mockMvc,
            JdbcTemplate jdbcTemplate,
            UserRegistrationService registrationService,
            ApiClientManagementService managementService) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
        this.registrationService = registrationService;
        this.managementService = managementService;
    }

    @Test
    void signedCatalogReturnsOnlySellablePublicFieldsAndHasNoProductSideEffects()
            throws Exception {
        insertCatalog();
        Credential credential = credential("public_fields", List.of("127.0.0.1"));
        int productCount = count("product_sku");
        long productVersionTotal = jdbcTemplate.queryForObject(
                "select coalesce(sum(version), 0) from product_sku", Long.class);

        mockMvc.perform(get(PRODUCTS_PATH))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("OPENAPI_AUTHENTICATION_FAILED"));
        mockMvc.perform(get(PRODUCTS_PATH).with(
                        SecurityMockMvcRequestPostProcessors.user("website-user").roles("USER")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("OPENAPI_AUTHENTICATION_FAILED"));

        SignedHeaders headers = sign(credential, PRODUCTS_PATH, null);
        mockMvc.perform(request(PRODUCTS_PATH, null, headers, "127.0.0.1"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.data.totalElements").value(4))
                .andExpect(jsonPath("$.data.items[0].skuCode").value("SIGNAL_CN_ANY"))
                .andExpect(jsonPath("$.data.items[0].countryCode").value("CN"))
                .andExpect(jsonPath("$.data.items[0].countryName").value("China"))
                .andExpect(jsonPath("$.data.items[0].serviceCode").value("SIGNAL"))
                .andExpect(jsonPath("$.data.items[0].serviceName").value("Signal"))
                .andExpect(jsonPath("$.data.items[0].salePrice").value("0.8800"))
                .andExpect(jsonPath("$.data.items[0].currency").value("CNY"))
                .andExpect(jsonPath("$.data.items[0].availability").value("SELLABLE"))
                .andExpect(content().string(not(containsString("\"id\""))))
                .andExpect(content().string(not(containsString("countryId"))))
                .andExpect(content().string(not(containsString("serviceId"))))
                .andExpect(content().string(not(containsString("supplier"))))
                .andExpect(content().string(not(containsString("cost"))))
                .andExpect(content().string(not(containsString("deleted"))))
                .andExpect(content().string(not(containsString("sortNo"))))
                .andExpect(content().string(not(containsString(credential.secret()))));

        assertEquals(productCount, count("product_sku"));
        assertEquals(productVersionTotal, jdbcTemplate.queryForObject(
                "select coalesce(sum(version), 0) from product_sku", Long.class));
        assertEquals(0, count("sms_order"));
        assertEquals(1, nonceCount(credential.clientId(), headers.nonce()));
    }

    @Test
    void publicCodeFiltersComposeAndPaginationUsesStableSortThenHiddenId() throws Exception {
        insertCatalog();
        Credential credential = credential("filters", List.of("127.0.0.1"));

        String firstPageQuery = "page=0&size=2";
        mockMvc.perform(signedRequest(credential, PRODUCTS_PATH, firstPageQuery))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(4))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.items[0].skuCode").value("SIGNAL_CN_ANY"))
                .andExpect(jsonPath("$.data.items[1].skuCode").value("TELEGRAM_US_ANY"));

        String secondPageQuery = "page=1&size=2";
        mockMvc.perform(signedRequest(credential, PRODUCTS_PATH, secondPageQuery))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].skuCode").value("TELEGRAM_CN_ANY"))
                .andExpect(jsonPath("$.data.items[1].skuCode").value("TELEGRAM_CN_MOBILE"));

        String combined = "countryCode=cn&serviceCode=telegram&operatorCode=mobile&currency=cny";
        mockMvc.perform(signedRequest(credential, PRODUCTS_PATH, combined))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].skuCode").value("TELEGRAM_CN_MOBILE"))
                .andExpect(jsonPath("$.data.items[0].salePrice").value("2.3400"))
                .andExpect(jsonPath("$.data.items[0].dailyLimitPerUser").doesNotExist());

        String empty = "countryCode=US&serviceCode=SIGNAL";
        mockMvc.perform(signedRequest(credential, PRODUCTS_PATH, empty))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0))
                .andExpect(jsonPath("$.data.items").isEmpty());
    }

    @Test
    void detailNormalizesSkuCodeAndUnavailableProductsShareNotFoundAppearance()
            throws Exception {
        insertCatalog();
        Credential credential = credential("detail", List.of("127.0.0.1"));

        String activePath = PRODUCTS_PATH + "/telegram_cn_any";
        mockMvc.perform(signedRequest(credential, activePath, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.skuCode").value("TELEGRAM_CN_ANY"))
                .andExpect(jsonPath("$.data.salePrice").value("1.2500"))
                .andExpect(jsonPath("$.data.availability").value("SELLABLE"));

        assertProductNotFound(credential, PRODUCTS_PATH + "/DRAFT_CN_ANY");
        assertProductNotFound(credential, PRODUCTS_PATH + "/WHATSAPP_CN_ANY");
        assertProductNotFound(credential, PRODUCTS_PATH + "/MISSING_SKU");

        String invalidQuery = "page=-1&size=101";
        SignedHeaders invalidHeaders = sign(credential, PRODUCTS_PATH, invalidQuery);
        mockMvc.perform(request(
                        PRODUCTS_PATH, invalidQuery, invalidHeaders, "127.0.0.1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRODUCT_INVALID_SKU_QUERY"));
        assertEquals(1, nonceCount(credential.clientId(), invalidHeaders.nonce()));
    }

    @Test
    void productEndpointReusesWhitelistAndReplayWithoutAParallelAuthenticationPath()
            throws Exception {
        insertCatalog();
        Credential credential = credential("security", List.of("203.0.113.0/24"));
        SignedHeaders headers = sign(credential, PRODUCTS_PATH, null);

        mockMvc.perform(request(PRODUCTS_PATH, null, headers, "198.51.100.8")
                        .header("X-Forwarded-For", "203.0.113.8"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("OPENAPI_AUTHENTICATION_FAILED"));
        assertEquals(0, nonceCount(credential.clientId(), headers.nonce()));

        mockMvc.perform(request(PRODUCTS_PATH, null, headers, "203.0.113.8"))
                .andExpect(status().isOk());
        mockMvc.perform(request(PRODUCTS_PATH, null, headers, "203.0.113.8"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("OPENAPI_AUTHENTICATION_FAILED"));
        assertEquals(1, nonceCount(credential.clientId(), headers.nonce()));
    }

    private void assertProductNotFound(Credential credential, String path) throws Exception {
        mockMvc.perform(signedRequest(credential, path, null))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("PRODUCT_SKU_NOT_FOUND"));
    }

    private MockHttpServletRequestBuilder signedRequest(
            Credential credential,
            String path,
            String rawQuery) throws Exception {
        return request(path, rawQuery, sign(credential, path, rawQuery), "127.0.0.1");
    }

    private Credential credential(String marker, List<String> whitelist) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        Long userId = registrationService.register(new RegisterUserCommand(
                "op_" + marker + "_" + suffix,
                "StrongPass123!",
                "Open API product test")).id();
        ApiClientSecretIssueResult created = managementService.create(new CreateApiClientCommand(
                userId,
                "Open API product client",
                60,
                null,
                "127.0.0.1",
                "open-product-create-" + marker));
        managementService.updateIpWhitelist(new UpdateApiClientIpWhitelistCommand(
                userId,
                created.client().clientId(),
                0,
                whitelist,
                "product query source restriction",
                "127.0.0.1",
                "open-product-whitelist-" + marker));
        return new Credential(userId, created.client().clientId(), created.clientSecret());
    }

    private static SignedHeaders sign(
            Credential credential,
            String path,
            String rawQuery) throws Exception {
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        String nonce = UUID.randomUUID().toString().replace("-", "");
        String canonical = OpenApiRequestCanonicalizer.canonicalize(
                "GET",
                path,
                rawQuery,
                new byte[0],
                timestamp,
                nonce,
                credential.clientId()).value();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(
                credential.secret().getBytes(StandardCharsets.UTF_8),
                "HmacSHA256"));
        return new SignedHeaders(
                credential.clientId(),
                timestamp,
                nonce,
                HEX.formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8))));
    }

    private static MockHttpServletRequestBuilder request(
            String path,
            String rawQuery,
            SignedHeaders headers,
            String sourceIp) {
        String target = rawQuery == null ? path : path + "?" + rawQuery;
        return get(URI.create(target))
                .with(request -> {
                    request.setRemoteAddr(sourceIp);
                    return request;
                })
                .header("X-Api-Client-Id", headers.clientId())
                .header("X-Api-Timestamp", headers.timestamp())
                .header("X-Api-Nonce", headers.nonce())
                .header("X-Api-Signature-Version", OpenApiRequestCanonicalizer.ALGORITHM)
                .header("X-Api-Signature", headers.signature());
    }

    private int nonceCount(String clientId, String nonce) {
        return jdbcTemplate.queryForObject("""
                select count(*) from biz_idempotency_record
                where scope = 'OPENAPI_SIGNATURE_NONCE'
                  and owner_id = ? and idempotency_key = ?
                """, Integer.class, clientId, nonce);
    }

    private int count(String table) {
        return jdbcTemplate.queryForObject("select count(*) from " + table, Integer.class);
    }

    private void insertCatalog() {
        insertCountry("CN", "China", "ACTIVE", false);
        insertCountry("US", "United States", "ACTIVE", false);
        insertCountry("GB", "United Kingdom", "INACTIVE", false);
        insertCountry("JP", "Japan", "ACTIVE", true);
        insertService("TELEGRAM", "Telegram", "ACTIVE", false);
        insertService("SIGNAL", "Signal", "ACTIVE", false);
        insertService("WHATSAPP", "WhatsApp", "INACTIVE", false);
        insertService("LINE", "Line", "ACTIVE", true);

        insertSku("TELEGRAM_CN_ANY", "CN", "TELEGRAM", "ANY",
                "1.2500", "CNY", 1200, 5, 10, "ACTIVE", false);
        insertSku("TELEGRAM_CN_MOBILE", "CN", "TELEGRAM", "MOBILE",
                "2.3400", "CNY", 1800, null, 10, "ACTIVE", false);
        insertSku("TELEGRAM_US_ANY", "US", "TELEGRAM", "ANY",
                "3.1000", "USD", 1200, 3, 5, "ACTIVE", false);
        insertSku("SIGNAL_CN_ANY", "CN", "SIGNAL", "ANY",
                "0.8800", "CNY", 900, 8, 1, "ACTIVE", false);
        insertSku("DRAFT_CN_ANY", "CN", "TELEGRAM", "DRAFT",
                "0.5000", "CNY", 1200, null, 20, "DRAFT", false);
        insertSku("WHATSAPP_CN_ANY", "CN", "WHATSAPP", "ANY",
                "1.1000", "CNY", 1200, null, 20, "ACTIVE", false);
        insertSku("TELEGRAM_GB_ANY", "GB", "TELEGRAM", "ANY",
                "1.2000", "GBP", 1200, null, 20, "ACTIVE", false);
        insertSku("LINE_JP_ANY", "JP", "LINE", "ANY",
                "1.3000", "JPY", 1200, null, 20, "ACTIVE", false);
        insertSku("DELETED_CN_ANY", "CN", "SIGNAL", "DELETED",
                "1.4000", "CNY", 1200, null, 20, "ACTIVE", true);
    }

    private void insertCountry(String code, String name, String status, boolean deleted) {
        jdbcTemplate.update("""
                insert into product_country (
                    country_code, name_cn, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, ?, 0, ?, 0, ?, current_timestamp, current_timestamp)
                """, code, name, status, deleted);
    }

    private void insertService(String code, String name, String status, boolean deleted) {
        jdbcTemplate.update("""
                insert into product_service (
                    service_code, service_name, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, ?, 0, ?, 0, ?, current_timestamp, current_timestamp)
                """, code, name, status, deleted);
    }

    private void insertSku(
            String skuCode,
            String countryCode,
            String serviceCode,
            String operatorCode,
            String price,
            String currency,
            int validitySeconds,
            Integer dailyLimit,
            int sortNo,
            String status,
            boolean deleted) {
        jdbcTemplate.update("""
                insert into product_sku (
                    sku_code, country_id, service_id, operator_code, sale_price, currency,
                    validity_seconds, daily_limit_per_user, sort_no, status, version, deleted,
                    created_at, updated_at)
                select ?, c.id, s.id, ?, cast(? as decimal(19,4)), ?, ?, ?, ?, ?, 0, ?,
                       current_timestamp, current_timestamp
                from product_country c cross join product_service s
                where c.country_code = ? and s.service_code = ?
                """,
                skuCode,
                operatorCode,
                price,
                currency,
                validitySeconds,
                dailyLimit,
                sortNo,
                status,
                deleted,
                countryCode,
                serviceCode);
    }

    private record Credential(Long userId, String clientId, String secret) {
    }

    private record SignedHeaders(
            String clientId,
            String timestamp,
            String nonce,
            String signature) {
    }
}
