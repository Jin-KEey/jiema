package com.apistation.risk;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.risk.api.RiskGuardDecision;
import com.apistation.risk.api.RiskLevel;
import com.apistation.risk.api.RiskRequestContext;
import com.apistation.risk.api.RiskRuleScope;
import com.apistation.risk.api.RiskRuleStatus;
import com.apistation.risk.internal.application.ChangeRiskRuleStatusCommand;
import com.apistation.risk.internal.application.CreateRiskRateLimitRuleCommand;
import com.apistation.risk.internal.application.RiskCounterDecision;
import com.apistation.risk.internal.application.RiskEventWriterService;
import com.apistation.risk.internal.application.RiskRateLimitRuleItem;
import com.apistation.risk.internal.application.RiskRateLimitService;
import com.apistation.risk.internal.application.RiskRuleManagementService;
import com.apistation.risk.internal.application.RiskRuleQueryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_RISK_RATE_LIMIT_INTEGRATION_TEST",
        matches = "(?i)true")
class RiskRateLimitMySqlIntegrationTests {

    private final UserRegistrationService registrationService;
    private final RiskRuleManagementService managementService;
    private final RiskRuleQueryService queryService;
    private final RiskEventWriterService eventWriterService;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    RiskRateLimitMySqlIntegrationTests(
            UserRegistrationService registrationService,
            RiskRuleManagementService managementService,
            RiskRuleQueryService queryService,
            RiskEventWriterService eventWriterService,
            JdbcTemplate jdbcTemplate) {
        this.registrationService = registrationService;
        this.managementService = managementService;
        this.queryService = queryService;
        this.eventWriterService = eventWriterService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("apistation.risk.rate-limit.enabled", () -> "false");
        registry.add("apistation.provider.mock.flow.enabled", () -> "false");
        registry.add("apistation.openapi.signature.enabled", () -> "false");
    }

    @Test
    void realMySqlPersistsVersionedRuleRedactedEventAndCleansAllRows() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        String username = "risk_mysql_" + suffix;
        String ruleCode = "MYSQL_IP_" + suffix.toUpperCase();
        String pathPattern = "/api/risk-mysql/" + suffix + "/**";
        Long userId = null;
        Long ruleId = null;
        try {
            userId = registrationService.register(new RegisterUserCommand(
                    username, "StrongPass123!", "MySQL 风控测试")).id();
            RiskRateLimitRuleItem created = managementService.create(
                    new CreateRiskRateLimitRuleCommand(
                            ruleCode, "MySQL IP 频率", RiskRuleScope.IP, 20,
                            "POST", pathPattern, 1, 60, RiskLevel.HIGH,
                            RiskRuleStatus.ACTIVE, userId, "127.0.0.1", "mysql-risk-create"));
            ruleId = created.id();

            assertEquals(10, jdbcTemplate.queryForObject(
                    "select count(*) from flyway_schema_history where success = 1", Integer.class));
            assertEquals("RATE_LIMIT", jdbcTemplate.queryForObject(
                    "select rule_type from risk_rule where id = ?", String.class, ruleId));
            assertTrue(jdbcTemplate.queryForObject(
                    "select cast(condition_json as char) from risk_rule where id = ?",
                    String.class, ruleId).contains(pathPattern));

            RiskRateLimitService service = new RiskRateLimitService(
                    queryService,
                    (id, hash, limit, window) -> new RiskCounterDecision(
                            false, 2, limit, 0, 30),
                    eventWriterService);
            RiskGuardDecision decision = service.evaluate(new RiskRequestContext(
                    userId, null, "POST", pathPattern.substring(0, pathPattern.length() - 3)
                    + "/private-value", "203.0.113.9", "mysql-risk-request"));
            assertFalse(decision.allowed());
            assertTrue(decision.eventNo().matches("RE[A-F0-9]{32}"));
            assertEquals("sha256:", jdbcTemplate.queryForObject(
                    "select left(subject_value, 7) from risk_event where event_no = ?",
                    String.class, decision.eventNo()));
            String detail = jdbcTemplate.queryForObject(
                    "select cast(detail_json as char) from risk_event where event_no = ?",
                    String.class, decision.eventNo());
            assertTrue(detail.contains(pathPattern));
            assertFalse(detail.contains("private-value"));

            RiskRateLimitRuleItem disabled = managementService.changeStatus(
                    new ChangeRiskRuleStatusCommand(
                            ruleId, RiskRuleStatus.DISABLED, created.version(),
                            "MySQL 门禁停用", userId, "127.0.0.1", "mysql-risk-disable"));
            assertEquals(1, disabled.version());
            assertEquals("DISABLED", jdbcTemplate.queryForObject(
                    "select status from risk_rule where id = ?", String.class, ruleId));
        } finally {
            if (ruleId != null) {
                jdbcTemplate.update("delete from risk_event where rule_id = ?", ruleId);
                jdbcTemplate.update("delete from risk_rule where id = ?", ruleId);
            } else {
                jdbcTemplate.update("delete from risk_rule where rule_code = ?", ruleCode);
            }
            if (userId != null) {
                jdbcTemplate.update("delete from sys_operation_log where operator_id = ?", userId);
                jdbcTemplate.update("delete from sys_login_log where user_id = ?", userId);
                jdbcTemplate.update("delete from sys_user_role where user_id = ?", userId);
                jdbcTemplate.update("delete from sys_user where id = ?", userId);
            }
            assertEquals(0, jdbcTemplate.queryForObject(
                    "select count(*) from risk_rule where rule_code = ?", Integer.class, ruleCode));
            assertEquals(0, jdbcTemplate.queryForObject(
                    "select count(*) from sys_user where username = ?", Integer.class, username));
        }
    }
}
