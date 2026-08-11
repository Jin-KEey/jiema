package com.apistation.performance;

import com.apistation.ApiStationApplication;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.security.crypto.password.PasswordEncoder;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "RUN_MYSQL_CAPACITY_BASELINE", matches = "(?i)true")
class CapacityBaselineMySqlIntegrationTests {

    private static final Pattern JDBC_URL_PATTERN = Pattern.compile(
            "^jdbc:mysql://([A-Za-z0-9.-]+)(?::(\\d+))?/([A-Za-z][A-Za-z0-9_]{0,63})(\\?.*)?$");
    private static final Pattern DATABASE_PATTERN = Pattern.compile("^apistation_p7006_[a-f0-9]{12}$");
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String TEST_PASSWORD = "P7006-Synthetic-Password-123!";
    private static final int HIKARI_MAXIMUM_POOL_SIZE = 32;

    @Test
    void isolatedHttpCapacityBaselinePreservesFundsIdempotencyAndTerminalUniqueness() throws Exception {
        CapacityReportWriter.deleteExisting("p7-006-mysql-http.json");
        JdbcSettings settings = JdbcSettings.fromEnvironment();
        MysqlCapacityProfile capacity = MysqlCapacityProfile.fromEnvironment();
        String database = "apistation_p7006_"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        assertDisposableDatabase(database);
        assertDatabaseAbsent(settings, database);

        ConfigurableApplicationContext context = null;
        boolean databaseCreated = false;
        try {
            createDatabase(settings, database);
            databaseCreated = true;
            Flyway flyway = Flyway.configure()
                    .dataSource(settings.databaseUrl(database), settings.username(), settings.password())
                    .locations("classpath:db/migration")
                    .cleanDisabled(true)
                    .load();
            assertEquals(18, flyway.migrate().migrationsExecuted);

            context = startApplication(settings, database);
            DataSource dataSource = context.getBean(DataSource.class);
            PasswordEncoder passwordEncoder = context.getBean(PasswordEncoder.class);
            int port = ((WebServerApplicationContext) context).getWebServer().getPort();
            URI baseUri = URI.create("http://127.0.0.1:" + port);
            int primaryInitialBalance = capacity.totalPrimaryCreates() + 2;
            Fixture fixture = seedFixture(
                    dataSource,
                    passwordEncoder.encode(TEST_PASSWORD),
                    primaryInitialBalance,
                    capacity.contentionBalance());
            AuthenticatedHttpClient primaryClient = AuthenticatedHttpClient.login(
                    baseUri, fixture.primaryUsername(), TEST_PASSWORD);
            AuthenticatedHttpClient contentionClient = AuthenticatedHttpClient.login(
                    baseUri, fixture.contentionUsername(), TEST_PASSWORD);

            LoadProfile writeProfile = capacity.writeProfile();
            LoadResult writeResult = ConcurrentLoadRunner.run(writeProfile, index -> {
                HttpResult response = primaryClient.createOrder(
                        fixture.skuId(), "p7006-write-" + index, "p7006-write-request-" + index);
                requireStatus(response, 201);
            });
            ConcurrentLoadRunner.assertMeets(writeProfile, writeResult);

            int writeCreates = writeProfile.warmupOperations() + writeProfile.operations();
            UserFundsSnapshot afterWrite = snapshot(dataSource, fixture.primaryUserId());
            assertEquals(writeCreates, afterWrite.orders());
            assertEquals(writeCreates, afterWrite.createdHistory());
            assertEquals(writeCreates, afterWrite.freezes());
            assertEquals(new BigDecimal("2.0000"), afterWrite.available());
            assertEquals(new BigDecimal(writeCreates + ".0000"), afterWrite.frozen());

            List<HttpResult> replayResponses = runSimultaneously(
                    capacity.replayConcurrency(),
                    index -> primaryClient.createOrder(
                            fixture.skuId(), "p7006-replay-one", "p7006-replay-request-" + index));
            assertEquals(1, replayResponses.stream().filter(response -> response.status() == 201).count());
            assertEquals(capacity.replayConcurrency() - 1L,
                    replayResponses.stream().filter(response -> response.status() == 200).count());
            Set<String> replayOrderNumbers = replayResponses.stream()
                    .map(HttpResult::orderNo)
                    .collect(java.util.stream.Collectors.toSet());
            assertEquals(1, replayOrderNumbers.size());

            HttpResult cancellable = primaryClient.createOrder(
                    fixture.skuId(), "p7006-cancel-order", "p7006-cancel-create");
            requireStatus(cancellable, 201);
            List<HttpResult> cancellationResponses = runSimultaneously(
                    capacity.cancellationConcurrency(),
                    index -> primaryClient.cancelOrder(
                            cancellable.orderNo(), 0, "synthetic cancellation", "p7006-cancel-" + index));
            assertTrue(cancellationResponses.stream().allMatch(response -> response.status() == 200));
            assertTrue(cancellationResponses.stream().allMatch(response -> "CANCELLED".equals(response.orderStatus())));

            List<HttpResult> contentionResponses = runSimultaneously(
                    capacity.contentionRequests(),
                    index -> contentionClient.createOrder(
                            fixture.skuId(), "p7006-contention-" + index, "p7006-contention-request-" + index));
            assertEquals(capacity.contentionBalance(),
                    contentionResponses.stream().filter(response -> response.status() == 201).count());
            assertEquals(capacity.contentionRequests() - capacity.contentionBalance(),
                    contentionResponses.stream().filter(response -> response.status() == 409
                            && "ORDER_INSUFFICIENT_BALANCE".equals(response.businessCode())).count());

            LoadProfile readProfile = capacity.readProfile();
            LoadResult readResult = ConcurrentLoadRunner.run(readProfile, index -> {
                HttpResult response = primaryClient.queryOrders();
                requireStatus(response, 200);
            });
            ConcurrentLoadRunner.assertMeets(readProfile, readResult);

            UserFundsSnapshot primary = snapshot(dataSource, fixture.primaryUserId());
            int expectedPrimaryOrders = writeCreates + 2;
            assertEquals(expectedPrimaryOrders, primary.orders());
            assertEquals(expectedPrimaryOrders, primary.createdHistory());
            assertEquals(1, primary.cancelledHistory());
            assertEquals(expectedPrimaryOrders, primary.freezes());
            assertEquals(1, primary.unfreezes());
            assertEquals(0, primary.debits());
            assertEquals(new BigDecimal("1.0000"), primary.available());
            assertEquals(new BigDecimal((writeCreates + 1) + ".0000"), primary.frozen());
            assertEquals(new BigDecimal(primaryInitialBalance + ".0000"),
                    primary.available().add(primary.frozen()));

            UserFundsSnapshot contention = snapshot(dataSource, fixture.contentionUserId());
            assertEquals(capacity.contentionBalance(), contention.orders());
            assertEquals(capacity.contentionBalance(), contention.createdHistory());
            assertEquals(capacity.contentionBalance(), contention.freezes());
            assertEquals(0, contention.unfreezes());
            assertEquals(new BigDecimal("0.0000"), contention.available());
            assertEquals(new BigDecimal(capacity.contentionBalance() + ".0000"), contention.frozen());
            assertEquals(0, negativeBalanceCount(dataSource));

            Map<String, Object> environment = new LinkedHashMap<>();
            environment.put("baselineScope", "LOCAL_REPRODUCIBLE_NOT_PRODUCTION_CAPACITY");
            environment.put("javaVersion", Runtime.version().toString());
            environment.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version"));
            environment.put("availableProcessors", Runtime.getRuntime().availableProcessors());
            environment.put("maxHeapBytes", Runtime.getRuntime().maxMemory());
            environment.put("mysqlVersion", mysqlVersion(dataSource));
            environment.put("hikariMaximumPoolSize", HIKARI_MAXIMUM_POOL_SIZE);
            environment.put("virtualThreads", true);
            environment.put("writeProfile", capacity.safeWriteProfile());
            environment.put("readProfile", capacity.safeReadProfile());
            Map<String, Object> invariants = new LinkedHashMap<>();
            invariants.put("idempotentReplaySingleOrder", true);
            invariants.put("singleCancellationTransitionAndUnfreeze", true);
            invariants.put("contentionNeverOverdraws", true);
            invariants.put("allBalancesNonNegative", true);
            invariants.put("orderHistoryFundsReferencesMatched", true);
            Path report = CapacityReportWriter.write(
                    "p7-006-mysql-http.json",
                    "MYSQL",
                    environment,
                    List.of(writeResult, readResult),
                    invariants);
            assertTrue(Files.isRegularFile(report));
        }
        finally {
            if (context != null) {
                context.close();
            }
            if (databaseCreated) {
                dropDisposableDatabase(settings, database);
            }
        }
    }

    private static ConfigurableApplicationContext startApplication(JdbcSettings settings, String database) {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("server.port", "0");
        properties.put("spring.datasource.url", settings.databaseUrl(database));
        properties.put("spring.datasource.driver-class-name", "com.mysql.cj.jdbc.Driver");
        properties.put("spring.datasource.username", settings.username());
        properties.put("spring.datasource.password", settings.password());
        properties.put("spring.datasource.hikari.minimum-idle", "4");
        properties.put("spring.datasource.hikari.maximum-pool-size", Integer.toString(HIKARI_MAXIMUM_POOL_SIZE));
        properties.put("spring.datasource.hikari.connection-timeout", "10000");
        properties.put("spring.jpa.hibernate.ddl-auto", "validate");
        properties.put("spring.flyway.enabled", "false");
        properties.put("apistation.order.timeout.enabled", "false");
        properties.put("apistation.provider.mock.flow.enabled", "false");
        properties.put("apistation.risk.rate-limit.enabled", "false");
        properties.put("apistation.openapi.signature.enabled", "false");
        properties.put("apistation.openapi.traffic.rate-limit-enabled", "false");
        properties.put("apistation.openapi.traffic.request-log-enabled", "false");
        properties.put("apistation.alerting.enabled", "false");
        properties.put("management.health.redis.enabled", "false");
        properties.put("springdoc.api-docs.enabled", "false");
        properties.put("springdoc.swagger-ui.enabled", "false");
        properties.put("logging.level.root", "WARN");
        properties.put("logging.level.com.apistation", "WARN");
        properties.put("spring.main.banner-mode", "off");
        return new SpringApplicationBuilder(ApiStationApplication.class)
                .profiles("test")
                .web(WebApplicationType.SERVLET)
                .initializers(applicationContext -> applicationContext.getEnvironment()
                        .getPropertySources()
                        .addFirst(new MapPropertySource("p7-006-capacity-database", properties)))
                .run(
                        "--logging.level.root=ERROR",
                        "--logging.level.com.apistation=ERROR",
                        "--spring.main.banner-mode=off");
    }

    private static Fixture seedFixture(
            DataSource dataSource,
            String passwordHash,
            int primaryBalance,
            int contentionBalance) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                long primaryUserId = insertUser(connection, "p7006_primary", passwordHash);
                long contentionUserId = insertUser(connection, "p7006_contention", passwordHash);
                insertWallet(connection, primaryUserId, primaryBalance);
                insertWallet(connection, contentionUserId, contentionBalance);
                long skuId = insertSku(connection);
                connection.commit();
                return new Fixture(
                        primaryUserId,
                        contentionUserId,
                        "p7006_primary",
                        "p7006_contention",
                        skuId);
            } catch (SQLException exception) {
                connection.rollback();
                throw exception;
            }
        }
    }

    private static long insertUser(Connection connection, String username, String passwordHash) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement("""
                INSERT INTO sys_user
                    (username, password_hash, nickname, user_type, status, version, deleted, created_at, updated_at)
                VALUES (?, ?, 'P7-006 synthetic', 'NORMAL', 'ACTIVE', 0, b'0', NOW(3), NOW(3))
                """)) {
            insert.setString(1, username);
            insert.setString(2, passwordHash);
            assertEquals(1, insert.executeUpdate());
        }
        long userId = queryLong(connection, "SELECT id FROM sys_user WHERE username=?", username);
        try (PreparedStatement role = connection.prepareStatement("""
                INSERT INTO sys_user_role (user_id, role_id, created_at)
                SELECT ?, id, NOW(3) FROM sys_role WHERE role_code='USER'
                """)) {
            role.setLong(1, userId);
            assertEquals(1, role.executeUpdate());
        }
        return userId;
    }

    private static void insertWallet(Connection connection, long userId, int balance) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO wallet_account
                    (user_id, currency, available_balance, frozen_balance, status, version, created_at, updated_at)
                VALUES (?, 'CNY', ?, 0.0000, 'ACTIVE', 0, NOW(3), NOW(3))
                """)) {
            statement.setLong(1, userId);
            statement.setBigDecimal(2, new BigDecimal(balance + ".0000"));
            assertEquals(1, statement.executeUpdate());
        }
    }

    private static long insertSku(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO product_country
                        (country_code, name_cn, sort_no, status, version, deleted, created_at, updated_at)
                    VALUES ('ZP', 'P7-006 synthetic country', 0, 'ACTIVE', 0, b'0', NOW(3), NOW(3))
                    """);
            statement.executeUpdate("""
                    INSERT INTO product_service
                        (service_code, service_name, platform_name, sort_no, status, version, deleted,
                         created_at, updated_at)
                    VALUES ('P7006', 'P7-006 synthetic service', 'SYNTHETIC', 0, 'ACTIVE', 0, b'0',
                            NOW(3), NOW(3))
                    """);
            statement.executeUpdate("""
                    INSERT INTO product_sku
                        (sku_code, country_id, service_id, operator_code, sale_price, currency,
                         validity_seconds, daily_limit_per_user, sort_no, status, version, deleted,
                         created_at, updated_at)
                    SELECT 'P7006-SKU', c.id, s.id, 'ANY', 1.0000, 'CNY', 1200, NULL, 0,
                           'ACTIVE', 0, b'0', NOW(3), NOW(3)
                    FROM product_country c CROSS JOIN product_service s
                    WHERE c.country_code='ZP' AND s.service_code='P7006'
                    """);
        }
        return queryLong(connection, "SELECT id FROM product_sku WHERE sku_code=?", "P7006-SKU");
    }

    private static UserFundsSnapshot snapshot(DataSource dataSource, long userId) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            BigDecimal available;
            BigDecimal frozen;
            try (PreparedStatement statement = connection.prepareStatement("""
                    SELECT available_balance, frozen_balance FROM wallet_account
                    WHERE user_id=? AND currency='CNY'
                    """)) {
                statement.setLong(1, userId);
                try (ResultSet rows = statement.executeQuery()) {
                    assertTrue(rows.next());
                    available = rows.getBigDecimal(1);
                    frozen = rows.getBigDecimal(2);
                }
            }
            return new UserFundsSnapshot(
                    available,
                    frozen,
                    count(connection, "SELECT COUNT(*) FROM sms_order WHERE user_id=?", userId),
                    count(connection, """
                            SELECT COUNT(*) FROM sms_order_status_log h
                            JOIN sms_order o ON o.id=h.order_id
                            WHERE o.user_id=? AND h.reason_code='ORDER_CREATED'
                            """, userId),
                    count(connection, """
                            SELECT COUNT(*) FROM sms_order_status_log h
                            JOIN sms_order o ON o.id=h.order_id
                            WHERE o.user_id=? AND h.reason_code='USER_CANCELLED'
                            """, userId),
                    count(connection, "SELECT COUNT(*) FROM wallet_transaction WHERE user_id=? AND biz_type='FREEZE'", userId),
                    count(connection, "SELECT COUNT(*) FROM wallet_transaction WHERE user_id=? AND biz_type='UNFREEZE'", userId),
                    count(connection, "SELECT COUNT(*) FROM wallet_transaction WHERE user_id=? AND biz_type='DEBIT'", userId));
        }
    }

    private static int negativeBalanceCount(DataSource dataSource) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("""
                     SELECT COUNT(*) FROM wallet_account
                     WHERE available_balance < 0 OR frozen_balance < 0
                     """)) {
            assertTrue(rows.next());
            return rows.getInt(1);
        }
    }

    private static String mysqlVersion(DataSource dataSource) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT VERSION()")) {
            assertTrue(rows.next());
            return rows.getString(1);
        }
    }

    private static int count(Connection connection, String sql, long userId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                return rows.getInt(1);
            }
        }
    }

    private static long queryLong(Connection connection, String sql, String value) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, value);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                return rows.getLong(1);
            }
        }
    }

    private static void requireStatus(HttpResult response, int expected) {
        if (response.status() != expected) {
            throw new UnexpectedHttpStatusException();
        }
    }

    private static List<HttpResult> runSimultaneously(int requests, HttpOperation operation) throws Exception {
        CountDownLatch ready = new CountDownLatch(requests);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(requests)) {
            List<Future<HttpResult>> futures = new ArrayList<>();
            for (int index = 0; index < requests; index++) {
                int operationIndex = index;
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return operation.run(operationIndex);
                }));
            }
            assertTrue(ready.await(30, TimeUnit.SECONDS));
            start.countDown();
            List<HttpResult> results = new ArrayList<>();
            for (Future<HttpResult> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        }
    }

    private static void assertDatabaseAbsent(JdbcSettings settings, String database) throws SQLException {
        try (Connection connection = DriverManager.getConnection(
                settings.adminUrl(), settings.username(), settings.password());
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME=?")) {
            statement.setString(1, database);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                assertEquals(0, rows.getInt(1));
            }
        }
    }

    private static void createDatabase(JdbcSettings settings, String database) throws SQLException {
        assertDisposableDatabase(database);
        try (Connection connection = DriverManager.getConnection(
                settings.adminUrl(), settings.username(), settings.password());
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE DATABASE `" + database
                    + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
        }
    }

    private static void dropDisposableDatabase(JdbcSettings settings, String database) throws SQLException {
        assertDisposableDatabase(database);
        try (Connection connection = DriverManager.getConnection(
                settings.adminUrl(), settings.username(), settings.password());
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("DROP DATABASE `" + database + "`");
        }
    }

    private static void assertDisposableDatabase(String database) {
        assertTrue(DATABASE_PATTERN.matcher(database).matches(),
                "capacity gate database must use the exact disposable naming convention");
    }

    private record Fixture(
            long primaryUserId,
            long contentionUserId,
            String primaryUsername,
            String contentionUsername,
            long skuId) {
    }

    private record UserFundsSnapshot(
            BigDecimal available,
            BigDecimal frozen,
            int orders,
            int createdHistory,
            int cancelledHistory,
            int freezes,
            int unfreezes,
            int debits) {
    }

    private record HttpResult(
            int status,
            String businessCode,
            String orderNo,
            String orderStatus) {
    }

    private static final class UnexpectedHttpStatusException extends RuntimeException {
    }

    @FunctionalInterface
    private interface HttpOperation {
        HttpResult run(int index) throws Exception;
    }

    private static final class AuthenticatedHttpClient {

        private final URI baseUri;
        private final HttpClient client;
        private final String csrfToken;

        private AuthenticatedHttpClient(URI baseUri, HttpClient client, String csrfToken) {
            this.baseUri = baseUri;
            this.client = client;
            this.csrfToken = csrfToken;
        }

        private static AuthenticatedHttpClient login(URI baseUri, String username, String password) throws Exception {
            CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
            HttpClient client = HttpClient.newBuilder()
                    .cookieHandler(cookies)
                    .connectTimeout(Duration.ofSeconds(5))
                    .version(HttpClient.Version.HTTP_1_1)
                    .build();
            String loginBody = OBJECT_MAPPER.writeValueAsString(Map.of(
                    "username", username,
                    "password", password));
            HttpResponse<String> login = client.send(
                    request(baseUri.resolve("/api/auth/login"), "POST", loginBody, null, null),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertEquals(200, login.statusCode());
            HttpResponse<String> csrf = client.send(
                    request(baseUri.resolve("/api/auth/csrf"), "GET", null, null, null),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertEquals(200, csrf.statusCode());
            String token = OBJECT_MAPPER.readTree(csrf.body()).path("data").path("token").asText();
            assertFalse(token.isBlank());
            return new AuthenticatedHttpClient(baseUri, client, token);
        }

        private HttpResult createOrder(long skuId, String idempotencyKey, String requestId) throws Exception {
            String body = OBJECT_MAPPER.writeValueAsString(Map.of(
                    "skuId", skuId,
                    "idempotencyKey", idempotencyKey));
            return send("/api/orders", "POST", body, requestId);
        }

        private HttpResult cancelOrder(
                String orderNo,
                long version,
                String reason,
                String requestId) throws Exception {
            String body = OBJECT_MAPPER.writeValueAsString(Map.of(
                    "version", version,
                    "reason", reason));
            return send("/api/orders/" + orderNo + "/cancel", "POST", body, requestId);
        }

        private HttpResult queryOrders() throws Exception {
            return send("/api/orders?page=0&size=20", "GET", null, null);
        }

        private HttpResult send(
                String path,
                String method,
                String body,
                String requestId) throws Exception {
            HttpResponse<String> response = client.send(
                    request(baseUri.resolve(path), method, body, csrfToken, requestId),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode json = OBJECT_MAPPER.readTree(response.body());
            return new HttpResult(
                    response.statusCode(),
                    json.path("code").asText(),
                    json.path("data").path("orderNo").asText(),
                    json.path("data").path("status").asText());
        }

        private static HttpRequest request(
                URI uri,
                String method,
                String body,
                String csrfToken,
                String requestId) {
            HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(15))
                    .header("Accept", "application/json");
            if (csrfToken != null) {
                builder.header("X-CSRF-TOKEN", csrfToken);
            }
            if (requestId != null) {
                builder.header("X-Request-Id", requestId);
            }
            if (body == null) {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                builder.header("Content-Type", "application/json");
                builder.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            }
            return builder.build();
        }
    }

    private record JdbcSettings(
            String server,
            int port,
            String query,
            String username,
            String password) {

        private static JdbcSettings fromEnvironment() {
            String jdbcUrl = System.getenv().getOrDefault(
                    "DB_URL",
                    "jdbc:mysql://localhost:3306/api_station?useUnicode=true&characterEncoding=UTF-8"
                            + "&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false");
            Matcher matcher = JDBC_URL_PATTERN.matcher(jdbcUrl);
            if (!matcher.matches()) {
                throw new IllegalArgumentException("DB_URL must be a standard MySQL TCP JDBC URL");
            }
            return new JdbcSettings(
                    matcher.group(1),
                    matcher.group(2) == null ? 3306 : Integer.parseInt(matcher.group(2)),
                    matcher.group(4) == null ? "" : matcher.group(4),
                    requiredEnvironment("DB_USERNAME"),
                    requiredEnvironment("DB_PASSWORD"));
        }

        private String adminUrl() {
            return "jdbc:mysql://" + server + ":" + port + "/mysql" + query;
        }

        private String databaseUrl(String database) {
            assertDisposableDatabase(database);
            return "jdbc:mysql://" + server + ":" + port + "/" + database + query;
        }
    }

    private record MysqlCapacityProfile(
            int writeWarmup,
            int writeOperations,
            int writeConcurrency,
            int readWarmup,
            int readOperations,
            int readConcurrency,
            int replayConcurrency,
            int cancellationConcurrency,
            int contentionRequests,
            int contentionBalance) {

        private static MysqlCapacityProfile fromEnvironment() {
            return new MysqlCapacityProfile(
                    integerEnvironment("P7_006_MYSQL_WRITE_WARMUP", 8, 0, 100),
                    integerEnvironment("P7_006_MYSQL_WRITE_OPERATIONS", 96, 32, 1_000),
                    integerEnvironment("P7_006_MYSQL_WRITE_CONCURRENCY", 16, 1, 64),
                    integerEnvironment("P7_006_MYSQL_READ_WARMUP", 100, 0, 1_000),
                    integerEnvironment("P7_006_MYSQL_READ_OPERATIONS", 1_000, 100, 10_000),
                    integerEnvironment("P7_006_MYSQL_READ_CONCURRENCY", 32, 1, 128),
                    integerEnvironment("P7_006_MYSQL_REPLAY_CONCURRENCY", 32, 2, 64),
                    integerEnvironment("P7_006_MYSQL_CANCEL_CONCURRENCY", 16, 2, 32),
                    integerEnvironment("P7_006_MYSQL_CONTENTION_REQUESTS", 32, 10, 64),
                    integerEnvironment("P7_006_MYSQL_CONTENTION_BALANCE", 10, 1, 32));
        }

        private MysqlCapacityProfile {
            if (writeConcurrency > writeOperations || readConcurrency > readOperations
                    || contentionBalance >= contentionRequests) {
                throw new IllegalArgumentException("MySQL capacity profile relationships are invalid");
            }
        }

        private int totalPrimaryCreates() {
            return writeWarmup + writeOperations;
        }

        private LoadProfile writeProfile() {
            return new LoadProfile(
                    "mysql-http-order-create",
                    writeWarmup,
                    writeOperations,
                    writeConcurrency,
                    5,
                    Duration.ofSeconds(2),
                    Duration.ofSeconds(5),
                    0);
        }

        private LoadProfile readProfile() {
            return new LoadProfile(
                    "mysql-http-order-query",
                    readWarmup,
                    readOperations,
                    readConcurrency,
                    50,
                    Duration.ofMillis(750),
                    Duration.ofMillis(1_500),
                    0);
        }

        private Map<String, Object> safeWriteProfile() {
            return safeProfile(writeProfile());
        }

        private Map<String, Object> safeReadProfile() {
            return safeProfile(readProfile());
        }
    }

    private static Map<String, Object> safeProfile(LoadProfile profile) {
        return Map.of(
                "warmupOperations", profile.warmupOperations(),
                "operations", profile.operations(),
                "concurrency", profile.concurrency(),
                "minimumThroughputPerSecond", profile.minimumThroughputPerSecond(),
                "maximumP95Millis", profile.maximumP95().toMillis(),
                "maximumP99Millis", profile.maximumP99().toMillis(),
                "maximumErrorRate", profile.maximumErrorRate());
    }

    private static int integerEnvironment(String name, int defaultValue, int minimum, int maximum) {
        String value = System.getenv(name);
        int parsed = value == null || value.isBlank() ? defaultValue : Integer.parseInt(value);
        if (parsed < minimum || parsed > maximum) {
            throw new IllegalArgumentException(name + " is outside the safe capacity range");
        }
        return parsed;
    }

    private static String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must be injected into the current Maven process");
        }
        return value;
    }
}
