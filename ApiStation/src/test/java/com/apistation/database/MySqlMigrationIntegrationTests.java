package com.apistation.database;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(named = "RUN_MYSQL_INTEGRATION_TEST", matches = "true")
class MySqlMigrationIntegrationTests {

    private final JdbcTemplate jdbcTemplate;

    @Autowired
    MySqlMigrationIntegrationTests(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    void flywayMigratesAnEmptyMySqlDatabase() {
        String version = jdbcTemplate.queryForObject("SELECT VERSION()", String.class);
        Integer businessTableCount = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM information_schema.TABLES
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_TYPE = 'BASE TABLE'
                  AND TABLE_NAME <> 'flyway_schema_history'
                """,
                Integer.class);
        Integer successfulMigrationCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1",
                Integer.class);
        Integer roleCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sys_role", Integer.class);
        Integer permissionCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sys_permission", Integer.class);
        Integer rolePermissionCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_role_permission",
                Integer.class);

        assertTrue(version.startsWith("8.0."), () -> "Expected MySQL 8.0, but got " + version);
        assertEquals(30, businessTableCount);
        assertEquals(18, successfulMigrationCount);
        assertEquals(2, roleCount);
        assertEquals(15, permissionCount);
        assertEquals(20, rolePermissionCount);
    }
}
