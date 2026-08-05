package com.apistation.risk;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.common.api.error.BusinessException;
import com.apistation.risk.api.RiskErrorCode;
import com.apistation.risk.api.RiskEventStatus;
import com.apistation.risk.api.RiskGuardDecision;
import com.apistation.risk.api.RiskLevel;
import com.apistation.risk.api.RiskRejectionType;
import com.apistation.risk.api.RiskRequestContext;
import com.apistation.risk.api.RiskRuleScope;
import com.apistation.risk.api.RiskRuleStatus;
import com.apistation.risk.internal.application.ChangeRiskEventStatusCommand;
import com.apistation.risk.internal.application.ChangeRiskRuleStatusCommand;
import com.apistation.risk.internal.application.CreateRiskBlacklistRuleCommand;
import com.apistation.risk.internal.application.RiskBlacklistManagementService;
import com.apistation.risk.internal.application.RiskBlacklistQueryService;
import com.apistation.risk.internal.application.RiskBlacklistRuleItem;
import com.apistation.risk.internal.application.RiskCounterDecision;
import com.apistation.risk.internal.application.RiskEventItem;
import com.apistation.risk.internal.application.RiskEventManagementService;
import com.apistation.risk.internal.application.RiskEventWriterService;
import com.apistation.risk.internal.application.RiskRateLimitService;
import com.apistation.risk.internal.application.RiskRuleQueryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_RISK_BLACKLIST_INTEGRATION_TEST",
        matches = "(?i)true")
class RiskBlacklistMySqlIntegrationTests {

    private final UserRegistrationService registrationService;
    private final RiskBlacklistManagementService managementService;
    private final RiskBlacklistQueryService blacklistQueryService;
    private final RiskRuleQueryService rateLimitQueryService;
    private final RiskEventWriterService eventWriterService;
    private final RiskEventManagementService eventManagementService;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    RiskBlacklistMySqlIntegrationTests(
            UserRegistrationService registrationService,
            RiskBlacklistManagementService managementService,
            RiskBlacklistQueryService blacklistQueryService,
            RiskRuleQueryService rateLimitQueryService,
            RiskEventWriterService eventWriterService,
            RiskEventManagementService eventManagementService,
            JdbcTemplate jdbcTemplate) {
        this.registrationService = registrationService;
        this.managementService = managementService;
        this.blacklistQueryService = blacklistQueryService;
        this.rateLimitQueryService = rateLimitQueryService;
        this.eventWriterService = eventWriterService;
        this.eventManagementService = eventManagementService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("apistation.risk.rate-limit.enabled", () -> "false");
        registry.add("apistation.provider.mock.flow.enabled", () -> "false");
        registry.add("apistation.openapi.signature.enabled", () -> "false");
    }

    @Test
    void realMySqlPersistsHashedBlacklistSerializesEventResolutionAndCleansRows() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        String username = "blacklist_mysql_" + suffix;
        String ruleCode = "MYSQL_BLOCK_" + suffix.toUpperCase();
        String pathPattern = "/api/blacklist-mysql/" + suffix + "/**";
        Long userId = null;
        Long ruleId = null;
        String eventNo = null;
        try {
            userId = registrationService.register(new RegisterUserCommand(
                    username, "StrongPass123!", "MySQL 黑名单测试")).id();
            RiskBlacklistRuleItem created = managementService.create(
                    new CreateRiskBlacklistRuleCommand(
                            ruleCode, "MySQL 用户黑名单", RiskRuleScope.USER, 1,
                            Long.toString(userId), "GET", pathPattern, RiskLevel.HIGH,
                            RiskRuleStatus.ACTIVE, userId, "127.0.0.1", "mysql-blacklist-create"));
            ruleId = created.id();

            assertEquals(10, jdbcTemplate.queryForObject(
                    "select count(*) from flyway_schema_history where success = 1", Integer.class));
            assertEquals("BLACKLIST", jdbcTemplate.queryForObject(
                    "select rule_type from risk_rule where id = ?", String.class, ruleId));
            assertEquals(created.subjectHash(), jdbcTemplate.queryForObject("""
                    select json_unquote(json_extract(condition_json, '$.subjectHash'))
                    from risk_rule where id = ?
                    """, String.class, ruleId));
            assertEquals(0, jdbcTemplate.queryForObject("""
                    select count(*) from risk_rule
                    where id = ? and json_contains_path(condition_json, 'one', '$.subjectValue')
                    """, Integer.class, ruleId));

            RiskRateLimitService service = new RiskRateLimitService(
                    blacklistQueryService,
                    rateLimitQueryService,
                    (id, hash, limit, window) ->
                            new RiskCounterDecision(true, 1, limit, Math.max(0, limit - 1), 0),
                    eventWriterService);
            RiskGuardDecision decision = service.evaluate(new RiskRequestContext(
                    userId, null, "GET",
                    pathPattern.substring(0, pathPattern.length() - 3) + "/private-value",
                    "203.0.113.77", "mysql-blacklist-request"));
            eventNo = decision.eventNo();
            assertFalse(decision.allowed());
            assertEquals(RiskRejectionType.BLACKLIST, decision.rejectionType());
            assertEquals("BLACKLIST_MATCHED", jdbcTemplate.queryForObject(
                    "select event_type from risk_event where event_no = ?", String.class, eventNo));
            assertEquals(created.subjectHash(), jdbcTemplate.queryForObject(
                    "select subject_value from risk_event where event_no = ?", String.class, eventNo));
            assertFalse(jdbcTemplate.queryForObject(
                    "select cast(detail_json as char) from risk_event where event_no = ?",
                    String.class, eventNo).contains("private-value"));

            CountDownLatch start = new CountDownLatch(1);
            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                long operator = userId;
                String targetEvent = eventNo;
                Future<Object> handled = executor.submit(() -> resolveAfterStart(
                        start, targetEvent, RiskEventStatus.HANDLED, operator, "确认风险"));
                Future<Object> ignored = executor.submit(() -> resolveAfterStart(
                        start, targetEvent, RiskEventStatus.IGNORED, operator, "确认误报"));
                start.countDown();
                List<Object> outcomes = List.of(handled.get(), ignored.get());
                assertEquals(1, outcomes.stream().filter(RiskEventItem.class::isInstance).count());
                assertEquals(1, outcomes.stream()
                        .filter(value -> value == RiskErrorCode.INVALID_EVENT_TRANSITION).count());
            } finally {
                executor.shutdownNow();
            }
            assertNotNull(jdbcTemplate.queryForObject(
                    "select handled_at from risk_event where event_no = ?",
                    java.sql.Timestamp.class, eventNo));

            RiskBlacklistRuleItem disabled = managementService.changeStatus(
                    new ChangeRiskRuleStatusCommand(
                            ruleId, RiskRuleStatus.DISABLED, created.version(), "MySQL 门禁解除",
                            userId, "127.0.0.1", "mysql-blacklist-disable"));
            assertEquals(1, disabled.version());
            assertTrue(service.evaluate(new RiskRequestContext(
                    userId, null, "GET",
                    pathPattern.substring(0, pathPattern.length() - 3) + "/after-disable",
                    "203.0.113.77", null)).allowed());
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

    private Object resolveAfterStart(
            CountDownLatch start,
            String eventNo,
            RiskEventStatus target,
            long operatorId,
            String remark) throws InterruptedException {
        start.await();
        try {
            return eventManagementService.changeStatus(new ChangeRiskEventStatusCommand(
                    eventNo, target, remark, operatorId, "127.0.0.1", target.name()));
        } catch (BusinessException exception) {
            return exception.errorCode();
        }
    }
}
