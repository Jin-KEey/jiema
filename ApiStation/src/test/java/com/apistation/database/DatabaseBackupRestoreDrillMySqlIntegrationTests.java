package com.apistation.database;

import com.apistation.ApiStationApplication;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

import javax.sql.DataSource;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "RUN_MYSQL_BACKUP_RESTORE_DRILL", matches = "(?i)true")
class DatabaseBackupRestoreDrillMySqlIntegrationTests {

    private static final Pattern JDBC_URL_PATTERN = Pattern.compile(
            "^jdbc:mysql://([A-Za-z0-9.-]+)(?::(\\d+))?/([A-Za-z][A-Za-z0-9_]{0,63})(\\?.*)?$");
    private static final Pattern SOURCE_DATABASE_PATTERN = Pattern.compile(
            "^apistation_p7005_source_[a-f0-9]{12}$");
    private static final Pattern TARGET_DATABASE_PATTERN = Pattern.compile(
            "^apistation_restore_[a-f0-9]{12}$");
    private static final String DEFAULT_MYSQL_BIN =
            "C:\\Program Files\\MySQL\\MySQL Server 8.0\\bin";

    @Test
    void isolatedLogicalBackupRestoresSchemaBusinessReferencesAndReadOnlyApplicationStartup() throws Exception {
        DrillSettings settings = DrillSettings.fromEnvironment();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String sourceDatabase = "apistation_p7005_source_" + suffix;
        String targetDatabase = "apistation_restore_" + suffix;
        assertDisposableDatabase(sourceDatabase, SOURCE_DATABASE_PATTERN);
        assertDisposableDatabase(targetDatabase, TARGET_DATABASE_PATTERN);

        Path projectRoot = Path.of("").toAbsolutePath().normalize();
        Path backupDirectory = Files.createTempDirectory("apistation-p7-005-").toAbsolutePath().normalize();
        assertFalse(backupDirectory.startsWith(projectRoot), "drill backup must stay outside the project workspace");
        boolean sourceCreated = false;
        boolean targetCreated = false;
        try {
            assertDatabaseAbsent(settings, sourceDatabase);
            assertDatabaseAbsent(settings, targetDatabase);
            createDatabase(settings, sourceDatabase);
            sourceCreated = true;

            Flyway sourceFlyway = Flyway.configure()
                    .dataSource(settings.databaseUrl(sourceDatabase), settings.username(), settings.password())
                    .locations("classpath:db/migration")
                    .cleanDisabled(true)
                    .load();
            assertEquals(18, sourceFlyway.migrate().migrationsExecuted);
            seedSyntheticFixture(settings, sourceDatabase);
            SchemaSnapshot sourceSchema = readSchemaSnapshot(settings, sourceDatabase);
            BusinessSnapshot sourceBusiness = readBusinessSnapshot(settings, sourceDatabase);
            assertEquals(30, sourceSchema.businessTableCount());
            assertEquals(List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11",
                            "12", "13", "14", "15", "16", "17", "18"),
                    sourceBusiness.migrationVersions());

            runPowerShell(settings, "New-ApiStationBackup.ps1", List.of(
                    "-Database", sourceDatabase,
                    "-DestinationDirectory", backupDirectory.toString(),
                    "-Server", settings.server(),
                    "-Port", Integer.toString(settings.port()),
                    "-Username", settings.username(),
                    "-MySqlBinDirectory", settings.mySqlBinDirectory().toString(),
                    "-RetentionHours", "1"));
            Path backup = onlyGeneratedBackup(backupDirectory);
            assertTrue(Files.size(backup) > 0);
            assertTrue(Files.isRegularFile(Path.of(backup + ".manifest.json")));

            createDatabase(settings, targetDatabase);
            targetCreated = true;
            createSyntheticRoutine(settings, targetDatabase);
            runPowerShellExpectFailure(settings, "Restore-ApiStationBackup.ps1", List.of(
                    "-BackupPath", backup.toString(),
                    "-TargetDatabase", targetDatabase,
                    "-ConfirmTargetDatabase", targetDatabase,
                    "-Server", settings.server(),
                    "-Port", Integer.toString(settings.port()),
                    "-Username", settings.username(),
                    "-MySqlBinDirectory", settings.mySqlBinDirectory().toString()));
            assertEquals(1, schemaObjectCount(settings, targetDatabase, "ROUTINES", "ROUTINE_SCHEMA"));
            assertEquals(0, schemaObjectCount(settings, targetDatabase, "TABLES", "TABLE_SCHEMA"));
            dropSyntheticRoutine(settings, targetDatabase);
            runPowerShell(settings, "Restore-ApiStationBackup.ps1", List.of(
                    "-BackupPath", backup.toString(),
                    "-TargetDatabase", targetDatabase,
                    "-ConfirmTargetDatabase", targetDatabase,
                    "-Server", settings.server(),
                    "-Port", Integer.toString(settings.port()),
                    "-Username", settings.username(),
                    "-MySqlBinDirectory", settings.mySqlBinDirectory().toString()));

            Flyway targetFlyway = Flyway.configure()
                    .dataSource(settings.databaseUrl(targetDatabase), settings.username(), settings.password())
                    .locations("classpath:db/migration")
                    .cleanDisabled(true)
                    .load();
            assertTrue(targetFlyway.validateWithResult().validationSuccessful);
            assertEquals(sourceSchema, readSchemaSnapshot(settings, targetDatabase));
            assertEquals(sourceBusiness, readBusinessSnapshot(settings, targetDatabase));
            assertReadOnlyApplicationStarts(settings, targetDatabase);
        }
        finally {
            if (targetCreated) {
                dropDisposableDatabase(settings, targetDatabase, TARGET_DATABASE_PATTERN);
            }
            if (sourceCreated) {
                dropDisposableDatabase(settings, sourceDatabase, SOURCE_DATABASE_PATTERN);
            }
            deleteDrillDirectory(backupDirectory);
        }
    }

    private static void seedSyntheticFixture(DrillSettings settings, String database) throws SQLException {
        try (Connection connection = DriverManager.getConnection(
                settings.databaseUrl(database), settings.username(), settings.password());
             Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.executeUpdate("""
                    INSERT INTO sys_user
                        (username, password_hash, nickname, user_type, status, version, deleted, created_at, updated_at)
                    VALUES
                        ('p7005_synthetic_user', '{noop}synthetic-not-a-login-secret', 'P7-005 synthetic',
                         'NORMAL', 'ACTIVE', 0, b'0', NOW(3), NOW(3))
                    """);
            long userId = queryLong(statement, "SELECT id FROM sys_user WHERE username='p7005_synthetic_user'");

            statement.executeUpdate("""
                    INSERT INTO product_country
                        (country_code, name_cn, sort_no, status, version, deleted, created_at, updated_at)
                    VALUES ('P7', 'P7-005 synthetic country', 0, 'ACTIVE', 0, b'0', NOW(3), NOW(3))
                    """);
            long countryId = queryLong(statement, "SELECT id FROM product_country WHERE country_code='P7'");
            statement.executeUpdate("""
                    INSERT INTO product_service
                        (service_code, service_name, platform_name, sort_no, status, version, deleted,
                         created_at, updated_at)
                    VALUES ('P7005', 'P7-005 synthetic service', 'SYNTHETIC', 0, 'ACTIVE', 0, b'0', NOW(3), NOW(3))
                    """);
            long serviceId = queryLong(statement, "SELECT id FROM product_service WHERE service_code='P7005'");
            statement.executeUpdate("""
                    INSERT INTO product_sku
                        (sku_code, country_id, service_id, operator_code, sale_price, currency,
                         validity_seconds, sort_no, status, version, deleted, created_at, updated_at)
                    VALUES ('P7005-SKU', %d, %d, 'ANY', 8.4321, 'CNY', 1200, 0,
                            'ACTIVE', 0, b'0', NOW(3), NOW(3))
                    """.formatted(countryId, serviceId));
            long skuId = queryLong(statement, "SELECT id FROM product_sku WHERE sku_code='P7005-SKU'");

            statement.executeUpdate("""
                    INSERT INTO provider
                        (provider_code, provider_name, provider_type, priority, status, health_status,
                         version, created_at, updated_at)
                    VALUES ('P7005-MOCK', 'P7-005 synthetic provider', 'MOCK', 1, 'ACTIVE', 'UP',
                            0, NOW(3), NOW(3))
                    """);
            long providerId = queryLong(statement, "SELECT id FROM provider WHERE provider_code='P7005-MOCK'");

            statement.executeUpdate("""
                    INSERT INTO wallet_account
                        (user_id, currency, available_balance, frozen_balance, status, version,
                         created_at, updated_at)
                    VALUES (%d, 'CNY', 91.5679, 8.4321, 'ACTIVE', 1, NOW(3), NOW(3))
                    """.formatted(userId));
            long accountId = queryLong(statement, "SELECT id FROM wallet_account WHERE user_id=" + userId);

            statement.executeUpdate("""
                    INSERT INTO sms_order
                        (order_no, user_id, product_sku_id, country_code_snapshot, service_code_snapshot,
                         sku_name_snapshot, sale_price, provider_cost, currency, status, idempotency_key,
                         current_provider_id, expires_at, version, created_at, updated_at)
                    VALUES ('P7005-ORDER', %d, %d, 'P7', 'P7005', 'P7-005 synthetic SKU',
                            8.4321, 1.2500, 'CNY', 'WAITING_MESSAGE', 'P7005-IDEMPOTENCY', %d,
                            DATE_ADD(NOW(3), INTERVAL 20 MINUTE), 3, NOW(3), NOW(3))
                    """.formatted(userId, skuId, providerId));
            long orderId = queryLong(statement, "SELECT id FROM sms_order WHERE order_no='P7005-ORDER'");

            statement.executeUpdate("""
                    INSERT INTO wallet_transaction
                        (transaction_no, account_id, user_id, biz_type, biz_no, direction, amount, currency,
                         available_before, available_after, frozen_before, frozen_after, idempotency_key,
                         remark, created_at)
                    VALUES ('P7005-TXN', %d, %d, 'FREEZE', 'P7005-ORDER', 'FREEZE', 8.4321, 'CNY',
                            100.0000, 91.5679, 0.0000, 8.4321, 'P7005-TXN-IDEMPOTENCY',
                            'synthetic restore fixture', NOW(3))
                    """.formatted(accountId, userId));
            statement.executeUpdate("""
                    INSERT INTO sms_order_status_log
                        (order_id, order_no, from_status, to_status, reason_code, operator_type, trace_id, created_at)
                    VALUES (%d, 'P7005-ORDER', 'CREATED', 'WAITING_MESSAGE', 'P7005_SYNTHETIC',
                            'SYSTEM', 'p7005-synthetic-trace', NOW(3))
                    """.formatted(orderId));
            statement.executeUpdate("""
                    INSERT INTO sms_number
                        (order_id, provider_id, country_code, phone_number_ciphertext,
                         phone_number_key_version, phone_number_masked, phone_number_hash,
                         external_number_id, status, allocated_at, expires_at, created_at, updated_at)
                    VALUES (%d, %d, 'P7', 'v2:synthetic-phone-ciphertext', 'synthetic-v2',
                            'synthetic-masked', REPEAT('a', 64), 'P7005-NUMBER', 'ACTIVE',
                            NOW(3), DATE_ADD(NOW(3), INTERVAL 20 MINUTE), NOW(3), NOW(3))
                    """.formatted(orderId, providerId));
            long numberId = queryLong(statement, "SELECT id FROM sms_number WHERE order_id=" + orderId);
            statement.executeUpdate("""
                    INSERT INTO sms_message
                        (order_id, number_id, provider_id, external_message_id, dedup_key,
                         content_ciphertext, content_key_version, content_masked, content_hash,
                         verification_code_ciphertext, verification_code_key_version,
                         verification_code_masked, received_at, created_at)
                    VALUES (%d, %d, %d, 'P7005-MESSAGE', REPEAT('b', 64),
                            'v2:synthetic-message-ciphertext', 'synthetic-v2', 'synthetic protected text',
                            REPEAT('c', 64), 'v2:synthetic-code-ciphertext', 'synthetic-v2',
                            'protected', NOW(3), NOW(3))
                    """.formatted(orderId, numberId, providerId));

            statement.executeUpdate("""
                    INSERT INTO api_client
                        (client_id, user_id, client_name, secret_hash, secret_ciphertext,
                         secret_key_version, rate_limit_per_minute, status, version, created_at, updated_at)
                    VALUES ('P7005-CLIENT', %d, 'P7-005 synthetic client', '{noop}synthetic-hash',
                            'v1:synthetic-client-ciphertext', 'synthetic-v1', 60, 'ACTIVE', 0, NOW(3), NOW(3))
                    """.formatted(userId));
            long clientId = queryLong(statement, "SELECT id FROM api_client WHERE client_id='P7005-CLIENT'");
            statement.executeUpdate("""
                    INSERT INTO api_request_log
                        (trace_id, request_id, api_client_id, user_id, idempotency_key, http_method,
                         request_path, client_ip, http_status, business_code, success, duration_ms,
                         request_hash, created_at)
                    VALUES ('p7005-openapi-trace', 'p7005-request', %d, %d, 'p7005-openapi-idempotency',
                            'GET', '/open-api/v1/orders/{orderNo}', '127.0.0.1', 200, 'COMMON_SUCCESS',
                            b'1', 1, REPEAT('d', 64), NOW(3))
                    """.formatted(clientId, userId));
            statement.executeUpdate("""
                    INSERT INTO risk_rule
                        (rule_code, rule_name, rule_type, scope, priority, action, condition_json,
                         status, version, created_at, updated_at)
                    VALUES ('P7005_RULE', 'P7-005 synthetic rule', 'RATE_LIMIT', 'USER', 1,
                            'REJECT', JSON_OBJECT('threshold', 1), 'ACTIVE', 0, NOW(3), NOW(3))
                    """);
            long ruleId = queryLong(statement, "SELECT id FROM risk_rule WHERE rule_code='P7005_RULE'");
            statement.executeUpdate("""
                    INSERT INTO risk_event
                        (event_no, rule_id, user_id, order_id, api_client_id, event_type, risk_level,
                         action, subject_type, subject_value, detail_json, client_ip, status,
                         created_at, updated_at)
                    VALUES ('P7005-EVENT', %d, %d, %d, %d, 'RATE_LIMIT', 'MEDIUM', 'REJECT',
                            'USER', 'synthetic', JSON_OBJECT('source', 'p7-005'), '127.0.0.1', 'OPEN',
                            NOW(3), NOW(3))
                    """.formatted(ruleId, userId, orderId, clientId));
            statement.executeUpdate("""
                    INSERT INTO sys_operation_log
                        (operator_id, operator_type, module, operation, target_type, target_id,
                         result, detail_json, client_ip, trace_id, created_at)
                    VALUES (%d, 'SYSTEM', 'database', 'P7005_SYNTHETIC', 'DRILL', 'synthetic',
                            'SUCCESS', JSON_OBJECT('source', 'p7-005'), '127.0.0.1',
                            'p7005-audit-trace', NOW(3))
                    """.formatted(userId));
            connection.commit();
        }
    }

    private static SchemaSnapshot readSchemaSnapshot(DrillSettings settings, String database) throws SQLException {
        try (Connection connection = DriverManager.getConnection(
                settings.databaseUrl(database), settings.username(), settings.password());
             Statement statement = connection.createStatement()) {
            statement.execute("SET SESSION group_concat_max_len=1048576");
            int tables = queryInt(statement, """
                    SELECT COUNT(*) FROM information_schema.TABLES
                    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_TYPE='BASE TABLE'
                      AND TABLE_NAME<>'flyway_schema_history'
                    """);
            String tablesHash = queryString(statement, """
                    SELECT SHA2(GROUP_CONCAT(CONCAT_WS('|', TABLE_NAME, ENGINE, TABLE_COLLATION)
                        ORDER BY TABLE_NAME SEPARATOR '\n'), 256)
                    FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()
                    """);
            String columnsHash = queryString(statement, """
                    SELECT SHA2(GROUP_CONCAT(CONCAT_WS('|', TABLE_NAME, ORDINAL_POSITION, COLUMN_NAME,
                        COLUMN_TYPE, IS_NULLABLE, COALESCE(COLUMN_DEFAULT, '<NULL>'), EXTRA)
                        ORDER BY TABLE_NAME, ORDINAL_POSITION SEPARATOR '\n'), 256)
                    FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE()
                    """);
            String indexesHash = queryString(statement, """
                    SELECT SHA2(GROUP_CONCAT(CONCAT_WS('|', TABLE_NAME, INDEX_NAME, NON_UNIQUE,
                        SEQ_IN_INDEX, COLUMN_NAME, COALESCE(SUB_PART, 0))
                        ORDER BY TABLE_NAME, INDEX_NAME, SEQ_IN_INDEX SEPARATOR '\n'), 256)
                    FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE()
                    """);
            String constraintsHash = queryString(statement, """
                    SELECT SHA2(GROUP_CONCAT(CONCAT_WS('|', TABLE_NAME, CONSTRAINT_NAME, CONSTRAINT_TYPE)
                        ORDER BY TABLE_NAME, CONSTRAINT_NAME SEPARATOR '\n'), 256)
                    FROM information_schema.TABLE_CONSTRAINTS WHERE CONSTRAINT_SCHEMA=DATABASE()
                    """);
            return new SchemaSnapshot(tables, tablesHash, columnsHash, indexesHash, constraintsHash);
        }
    }

    private static BusinessSnapshot readBusinessSnapshot(DrillSettings settings, String database) throws SQLException {
        try (Connection connection = DriverManager.getConnection(
                settings.databaseUrl(database), settings.username(), settings.password());
             Statement statement = connection.createStatement()) {
            List<String> migrationVersions = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery(
                    "SELECT version FROM flyway_schema_history WHERE success=1 ORDER BY installed_rank")) {
                while (rows.next()) {
                    migrationVersions.add(rows.getString(1));
                }
            }

            Map<String, Long> rowCounts = new LinkedHashMap<>();
            try (ResultSet tables = statement.executeQuery("""
                    SELECT TABLE_NAME FROM information_schema.TABLES
                    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_TYPE='BASE TABLE'
                    ORDER BY TABLE_NAME
                    """)) {
                List<String> names = new ArrayList<>();
                while (tables.next()) {
                    names.add(tables.getString(1));
                }
                for (String name : names) {
                    if (!name.matches("^[a-z0-9_]+$")) {
                        throw new SQLException("Unexpected table identifier in isolated drill schema");
                    }
                    rowCounts.put(name, queryLong(statement, "SELECT COUNT(*) FROM `" + name + "`"));
                }
            }

            return new BusinessSnapshot(
                    migrationVersions,
                    rowCounts,
                    queryBigDecimal(statement, "SELECT available_balance FROM wallet_account WHERE user_id=(SELECT id FROM sys_user WHERE username='p7005_synthetic_user')"),
                    queryBigDecimal(statement, "SELECT frozen_balance FROM wallet_account WHERE user_id=(SELECT id FROM sys_user WHERE username='p7005_synthetic_user')"),
                    queryBigDecimal(statement, "SELECT amount FROM wallet_transaction WHERE transaction_no='P7005-TXN'"),
                    queryBigDecimal(statement, "SELECT sale_price FROM sms_order WHERE order_no='P7005-ORDER'"),
                    queryString(statement, "SELECT phone_number_ciphertext FROM sms_number WHERE external_number_id='P7005-NUMBER'"),
                    queryString(statement, "SELECT content_ciphertext FROM sms_message WHERE external_message_id='P7005-MESSAGE'"),
                    queryString(statement, "SELECT verification_code_ciphertext FROM sms_message WHERE external_message_id='P7005-MESSAGE'"),
                    queryString(statement, "SELECT secret_ciphertext FROM api_client WHERE client_id='P7005-CLIENT'"),
                    queryInt(statement, """
                            SELECT COUNT(*) FROM sms_order o
                            JOIN sms_order_status_log h ON h.order_id=o.id AND h.order_no=o.order_no
                            JOIN wallet_transaction t ON t.biz_no=o.order_no
                            JOIN wallet_account a ON a.id=t.account_id AND a.user_id=o.user_id
                            WHERE o.order_no='P7005-ORDER'
                            """),
                    queryInt(statement, """
                            SELECT COUNT(*) FROM api_request_log l
                            JOIN api_client c ON c.id=l.api_client_id AND c.user_id=l.user_id
                            JOIN risk_event e ON e.api_client_id=c.id AND e.user_id=c.user_id
                            JOIN sms_order o ON o.id=e.order_id AND o.user_id=e.user_id
                            WHERE l.trace_id='p7005-openapi-trace' AND e.event_no='P7005-EVENT'
                            """),
                    queryInt(statement, "SELECT COUNT(*) FROM sys_operation_log WHERE trace_id='p7005-audit-trace'"));
        }
    }

    private static void assertReadOnlyApplicationStarts(DrillSettings settings, String database) throws SQLException {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("spring.datasource.url", settings.databaseUrl(database));
        properties.put("spring.datasource.driver-class-name", "com.mysql.cj.jdbc.Driver");
        properties.put("spring.datasource.username", settings.username());
        properties.put("spring.datasource.password", settings.password());
        properties.put("spring.datasource.hikari.minimum-idle", "0");
        properties.put("spring.datasource.hikari.maximum-pool-size", "2");
        properties.put("spring.datasource.hikari.read-only", "true");
        properties.put("spring.jpa.hibernate.ddl-auto", "validate");
        properties.put("spring.flyway.enabled", "false");
        properties.put("apistation.order.timeout.enabled", "false");
        properties.put("apistation.provider.mock.flow.enabled", "false");
        properties.put("apistation.alerting.enabled", "false");
        properties.put("management.health.redis.enabled", "false");
        properties.put("springdoc.api-docs.enabled", "false");
        properties.put("springdoc.swagger-ui.enabled", "false");
        properties.put("spring.main.banner-mode", "off");

        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(ApiStationApplication.class)
                .profiles("test")
                .web(WebApplicationType.NONE)
                .initializers(applicationContext -> applicationContext.getEnvironment()
                        .getPropertySources()
                        .addFirst(new MapPropertySource("p7-005-restored-database", properties)))
                .run()) {
            DataSource dataSource = context.getBean(DataSource.class);
            assertNotNull(dataSource);
            try (Connection connection = dataSource.getConnection();
                 PreparedStatement statement = connection.prepareStatement(
                         "SELECT status FROM sms_order WHERE order_no='P7005-ORDER'");
                 ResultSet rows = statement.executeQuery()) {
                assertTrue(connection.isReadOnly());
                assertTrue(rows.next());
                assertEquals("WAITING_MESSAGE", rows.getString(1));
            }
        }
    }

    private static void runPowerShell(DrillSettings settings, String scriptName, List<String> arguments)
            throws IOException, InterruptedException {
        Path script = Path.of("ops", "database", scriptName).toAbsolutePath().normalize();
        assertTrue(Files.isRegularFile(script), "database operation script must exist");
        List<String> command = new ArrayList<>();
        command.add("powershell.exe");
        command.add("-NoProfile");
        command.add("-NonInteractive");
        command.add("-ExecutionPolicy");
        command.add("Bypass");
        command.add("-File");
        command.add(script.toString());
        command.addAll(arguments);

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        builder.environment().put("DB_PASSWORD", settings.password());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        if (exitCode != 0) {
            String boundedOutput = output.length() <= 2000 ? output : output.substring(output.length() - 2000);
            throw new AssertionError(scriptName + " failed with exit code " + exitCode
                    + "; bounded diagnostic output: " + boundedOutput);
        }
    }

    private static void runPowerShellExpectFailure(
            DrillSettings settings,
            String scriptName,
            List<String> arguments) throws IOException, InterruptedException {
        Path script = Path.of("ops", "database", scriptName).toAbsolutePath().normalize();
        assertTrue(Files.isRegularFile(script), "database operation script must exist");
        List<String> command = new ArrayList<>();
        command.add("powershell.exe");
        command.add("-NoProfile");
        command.add("-NonInteractive");
        command.add("-ExecutionPolicy");
        command.add("Bypass");
        command.add("-File");
        command.add(script.toString());
        command.addAll(arguments);

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        builder.environment().put("DB_PASSWORD", settings.password());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        process.getInputStream().readAllBytes();
        int exitCode = process.waitFor();
        assertNotEquals(0, exitCode, "restore must fail closed before importing into a non-empty target");
    }

    private static Path onlyGeneratedBackup(Path directory) throws IOException {
        try (var paths = Files.list(directory)) {
            List<Path> backups = paths
                    .filter(path -> path.getFileName().toString()
                            .matches("^apistation-backup-\\d{8}T\\d{6}Z-[a-f0-9]{12}\\.sql$"))
                    .toList();
            assertEquals(1, backups.size());
            return backups.getFirst().toAbsolutePath().normalize();
        }
    }

    private static void assertDatabaseAbsent(DrillSettings settings, String database) throws SQLException {
        try (Connection connection = DriverManager.getConnection(
                settings.adminUrl(), settings.username(), settings.password());
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME=?")) {
            statement.setString(1, database);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                assertEquals(0, rows.getInt(1), "random disposable database name must be unused");
            }
        }
    }

    private static void createDatabase(DrillSettings settings, String database) throws SQLException {
        assertTrue(SOURCE_DATABASE_PATTERN.matcher(database).matches()
                || TARGET_DATABASE_PATTERN.matcher(database).matches());
        try (Connection connection = DriverManager.getConnection(
                settings.adminUrl(), settings.username(), settings.password());
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE DATABASE `" + database
                    + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
        }
    }

    private static void createSyntheticRoutine(DrillSettings settings, String database) throws SQLException {
        assertDisposableDatabase(database, TARGET_DATABASE_PATTERN);
        try (Connection connection = DriverManager.getConnection(
                settings.databaseUrl(database), settings.username(), settings.password());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE PROCEDURE p7007_empty_guard() SELECT 1");
        }
    }

    private static void dropSyntheticRoutine(DrillSettings settings, String database) throws SQLException {
        assertDisposableDatabase(database, TARGET_DATABASE_PATTERN);
        try (Connection connection = DriverManager.getConnection(
                settings.databaseUrl(database), settings.username(), settings.password());
             Statement statement = connection.createStatement()) {
            statement.execute("DROP PROCEDURE p7007_empty_guard");
        }
    }

    private static int schemaObjectCount(
            DrillSettings settings,
            String database,
            String informationSchemaTable,
            String schemaColumn) throws SQLException {
        assertDisposableDatabase(database, TARGET_DATABASE_PATTERN);
        assertTrue(List.of("ROUTINES", "TABLES").contains(informationSchemaTable));
        assertTrue(List.of("ROUTINE_SCHEMA", "TABLE_SCHEMA").contains(schemaColumn));
        try (Connection connection = DriverManager.getConnection(
                settings.adminUrl(), settings.username(), settings.password());
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM information_schema." + informationSchemaTable
                             + " WHERE " + schemaColumn + "=?")) {
            statement.setString(1, database);
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                return rows.getInt(1);
            }
        }
    }

    private static void dropDisposableDatabase(
            DrillSettings settings,
            String database,
            Pattern requiredPattern) throws SQLException {
        assertDisposableDatabase(database, requiredPattern);
        try (Connection connection = DriverManager.getConnection(
                settings.adminUrl(), settings.username(), settings.password());
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("DROP DATABASE `" + database + "`");
        }
    }

    private static void assertDisposableDatabase(String database, Pattern requiredPattern) {
        assertTrue(requiredPattern.matcher(database).matches(),
                "destructive drill operations require an exact disposable database name");
    }

    private static void deleteDrillDirectory(Path directory) throws IOException {
        Path absolute = directory.toAbsolutePath().normalize();
        Path tempRoot = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize();
        assertTrue(absolute.startsWith(tempRoot));
        assertTrue(absolute.getFileName().toString().startsWith("apistation-p7-005-"));
        try (var paths = Files.walk(absolute)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    private static long queryLong(Statement statement, String sql) throws SQLException {
        try (ResultSet rows = statement.executeQuery(sql)) {
            assertTrue(rows.next());
            return rows.getLong(1);
        }
    }

    private static int queryInt(Statement statement, String sql) throws SQLException {
        return Math.toIntExact(queryLong(statement, sql));
    }

    private static String queryString(Statement statement, String sql) throws SQLException {
        try (ResultSet rows = statement.executeQuery(sql)) {
            assertTrue(rows.next());
            return rows.getString(1);
        }
    }

    private static BigDecimal queryBigDecimal(Statement statement, String sql) throws SQLException {
        try (ResultSet rows = statement.executeQuery(sql)) {
            assertTrue(rows.next());
            return rows.getBigDecimal(1);
        }
    }

    private record SchemaSnapshot(
            int businessTableCount,
            String tablesHash,
            String columnsHash,
            String indexesHash,
            String constraintsHash) {
    }

    private record BusinessSnapshot(
            List<String> migrationVersions,
            Map<String, Long> rowCounts,
            BigDecimal availableBalance,
            BigDecimal frozenBalance,
            BigDecimal transactionAmount,
            BigDecimal orderPrice,
            String phoneCiphertext,
            String messageCiphertext,
            String verificationCodeCiphertext,
            String clientSecretCiphertext,
            int orderHistoryFundsReferenceCount,
            int openApiRiskReferenceCount,
            int operationAuditCount) {
    }

    private record DrillSettings(
            String server,
            int port,
            String query,
            String username,
            String password,
            Path mySqlBinDirectory) {

        private static DrillSettings fromEnvironment() {
            String jdbcUrl = System.getenv().getOrDefault(
                    "DB_URL",
                    "jdbc:mysql://localhost:3306/api_station?useUnicode=true&characterEncoding=UTF-8"
                            + "&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false");
            Matcher matcher = JDBC_URL_PATTERN.matcher(jdbcUrl);
            if (!matcher.matches()) {
                throw new IllegalArgumentException("DB_URL must be a standard MySQL TCP JDBC URL for the drill");
            }
            String server = matcher.group(1);
            int port = matcher.group(2) == null ? 3306 : Integer.parseInt(matcher.group(2));
            String query = matcher.group(4) == null ? "" : matcher.group(4);
            String username = requiredEnvironment("DB_USERNAME");
            String password = requiredEnvironment("DB_PASSWORD");
            Path bin = Path.of(System.getenv().getOrDefault("MYSQL_BIN_DIR", DEFAULT_MYSQL_BIN))
                    .toAbsolutePath().normalize();
            if (!Files.isRegularFile(bin.resolve("mysql.exe"))
                    || !Files.isRegularFile(bin.resolve("mysqldump.exe"))) {
                throw new IllegalArgumentException("MySQL 8 client tools are unavailable");
            }
            return new DrillSettings(server, port, query, username, password, bin);
        }

        private String adminUrl() {
            return "jdbc:mysql://" + server + ":" + port + "/mysql" + query;
        }

        private String databaseUrl(String database) {
            if (!SOURCE_DATABASE_PATTERN.matcher(database).matches()
                    && !TARGET_DATABASE_PATTERN.matcher(database).matches()) {
                throw new IllegalArgumentException("database URL is restricted to disposable drill schemas");
            }
            return "jdbc:mysql://" + server + ":" + port + "/" + database + query;
        }

        private static String requiredEnvironment(String name) {
            String value = System.getenv(name);
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException(name + " must be injected into the current Maven process");
            }
            return value;
        }
    }
}
