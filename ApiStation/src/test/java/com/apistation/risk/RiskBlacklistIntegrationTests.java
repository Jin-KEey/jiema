package com.apistation.risk;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.risk.api.RiskControlUnavailableException;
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
import com.apistation.risk.internal.application.UpdateRiskBlacklistRuleCommand;
import com.apistation.risk.internal.domain.RiskEvent;
import com.apistation.risk.internal.domain.RiskEventRepository;
import com.apistation.risk.internal.domain.RiskEventSearchCriteria;
import com.apistation.risk.internal.domain.RiskEventSearchResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Sql(
        scripts = {"/sql/auth-registration-schema.sql", "/sql/risk-rate-limit-schema.sql"},
        executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class RiskBlacklistIntegrationTests {

    private final UserRegistrationService registrationService;
    private final RiskBlacklistManagementService managementService;
    private final RiskBlacklistQueryService blacklistQueryService;
    private final RiskRuleQueryService rateLimitQueryService;
    private final RiskEventWriterService eventWriterService;
    private final RiskEventManagementService eventManagementService;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    @Autowired
    RiskBlacklistIntegrationTests(
            UserRegistrationService registrationService,
            RiskBlacklistManagementService managementService,
            RiskBlacklistQueryService blacklistQueryService,
            RiskRuleQueryService rateLimitQueryService,
            RiskEventWriterService eventWriterService,
            RiskEventManagementService eventManagementService,
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper) {
        this.registrationService = registrationService;
        this.managementService = managementService;
        this.blacklistQueryService = blacklistQueryService;
        this.rateLimitQueryService = rateLimitQueryService;
        this.eventWriterService = eventWriterService;
        this.eventManagementService = eventManagementService;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    @Test
    void targetValuesAreNormalizedHashedAndNeverPersistedInRuleOrAuditDetails() {
        long operatorId = register("blacklist_hash_admin");
        RiskBlacklistRuleItem user = create(
                operatorId, "BLOCK_USER", RiskRuleScope.USER, Long.toString(operatorId),
                "/api/orders/**");
        RiskBlacklistRuleItem ip = create(
                operatorId, "BLOCK_IP", RiskRuleScope.IP, "010.000.000.001",
                "/api/auth/login");
        RiskBlacklistRuleItem client = create(
                operatorId, "BLOCK_CLIENT", RiskRuleScope.API_CLIENT, "0007001",
                "/open-api/orders/**");
        RiskBlacklistRuleItem global = create(
                operatorId, "BLOCK_GLOBAL", RiskRuleScope.GLOBAL, null,
                "/api/maintenance/**");

        RiskBlacklistRuleItem updatedUser = managementService.update(
                new UpdateRiskBlacklistRuleCommand(
                        user.id(), "更新后的用户黑名单", RiskRuleScope.USER, 2,
                        null, "POST", "/api/orders/**", RiskLevel.MEDIUM,
                        user.version(), "仅更新路由并保留目标摘要", operatorId,
                        "127.0.0.1", "blacklist-update"));

        assertTrue(user.subjectHash().matches("sha256:[0-9a-f]{64}"));
        assertEquals(user.subjectHash(), updatedUser.subjectHash());
        assertEquals(1, updatedUser.version());
        assertTrue(ip.subjectHash().matches("sha256:[0-9a-f]{64}"));
        assertTrue(client.subjectHash().matches("sha256:[0-9a-f]{64}"));
        assertNotEquals(ip.subjectHash(), client.subjectHash());
        assertEquals(null, global.subjectHash());
        assertEquals(4, blacklistQueryService.search(
                new com.apistation.risk.internal.application.RiskRuleQuery(
                        null, null, RiskRuleStatus.ACTIVE, 0, 20)).totalElements());

        List<String> conditions = jdbcTemplate.queryForList(
                "select condition_json from risk_rule order by id", String.class);
        assertEquals(4, conditions.size());
        assertTrue(conditions.stream().noneMatch(value ->
                value.contains("010.000.000.001") || value.contains("0007001")
                        || value.contains("subjectValue")));
        List<String> audits = jdbcTemplate.queryForList("""
                select detail_json from sys_operation_log
                where operation = 'RISK_BLACKLIST_RULE_CREATE'
                order by id
                """, String.class);
        assertEquals(4, audits.size());
        assertTrue(audits.stream().noneMatch(value ->
                value.contains("010.000.000.001") || value.contains("0007001")));
    }

    @Test
    void runtimeRejectsMatchingSubjectBeforeRateLimitWritesControlledEventAndDisableRestoresAccess() {
        long operatorId = register("blacklist_runtime_admin");
        RiskBlacklistRuleItem rule = create(
                operatorId, "BLOCK_RUNTIME_USER", RiskRuleScope.USER,
                Long.toString(operatorId), "/api/orders/**");
        OperationalMetrics metrics = mock(OperationalMetrics.class);
        RiskRateLimitService service = service(eventWriterService, metrics);
        RiskRequestContext matching = new RiskRequestContext(
                operatorId, null, "GET", "/api/orders/private-secret", "10.20.30.40", "request-1");

        assertTrue(service.evaluate(new RiskRequestContext(
                operatorId + 1, null, "GET", "/api/orders/1", "10.20.30.40", null)).allowed());
        RiskGuardDecision rejected = service.evaluate(matching);
        assertFalse(rejected.allowed());
        assertEquals(RiskRejectionType.BLACKLIST, rejected.rejectionType());
        assertEquals(0, rejected.retryAfterSeconds());
        assertTrue(rejected.eventNo().matches("RE[A-F0-9]{32}"));
        verify(metrics).recordRiskRejection("BLACKLIST");

        assertEquals("BLACKLIST_MATCHED", jdbcTemplate.queryForObject(
                "select event_type from risk_event where event_no = ?",
                String.class, rejected.eventNo()));
        assertEquals(0, jdbcTemplate.queryForObject("""
                select count(*) from risk_event
                where event_no = ? and (
                    subject_value not regexp '^sha256:[0-9a-f]{64}$'
                    or detail_json like '%private-secret%')
                """, Integer.class, rejected.eventNo()));

        managementService.changeStatus(new ChangeRiskRuleStatusCommand(
                rule.id(), RiskRuleStatus.DISABLED, rule.version(), "解除误封",
                operatorId, "127.0.0.1", "disable-1"));
        assertTrue(service.evaluate(matching).allowed());
    }

    @Test
    void openEventCanReachExactlyOneTerminalStateUnderConcurrentHandling() throws Exception {
        long operatorId = register("blacklist_event_admin");
        create(operatorId, "BLOCK_EVENT_USER", RiskRuleScope.USER,
                Long.toString(operatorId), "/api/event/**");
        RiskGuardDecision rejected = service(eventWriterService).evaluate(new RiskRequestContext(
                operatorId, null, "POST", "/api/event/1", "127.0.0.1", "event-request"));
        assertFalse(rejected.allowed());

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Object> handled = executor.submit(() -> changeAfterStart(
                    start, rejected.eventNo(), RiskEventStatus.HANDLED, operatorId, "确认风险"));
            Future<Object> ignored = executor.submit(() -> changeAfterStart(
                    start, rejected.eventNo(), RiskEventStatus.IGNORED, operatorId, "确认误报"));
            start.countDown();
            Object first = handled.get();
            Object second = ignored.get();
            long successes = List.of(first, second).stream()
                    .filter(RiskEventItem.class::isInstance).count();
            long conflicts = List.of(first, second).stream()
                    .filter(value -> value == RiskErrorCode.INVALID_EVENT_TRANSITION).count();
            assertEquals(1, successes);
            assertEquals(1, conflicts);
        } finally {
            executor.shutdownNow();
        }

        String status = jdbcTemplate.queryForObject(
                "select status from risk_event where event_no = ?", String.class, rejected.eventNo());
        assertTrue("HANDLED".equals(status) || "IGNORED".equals(status));
        assertEquals(operatorId, jdbcTemplate.queryForObject(
                "select handled_by from risk_event where event_no = ?", Long.class, rejected.eventNo()));
        assertNotNull(jdbcTemplate.queryForObject(
                "select handled_at from risk_event where event_no = ?",
                java.sql.Timestamp.class, rejected.eventNo()));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operation in ('RISK_EVENT_HANDLE', 'RISK_EVENT_IGNORE')
                  and result = 'SUCCESS'
                """, Integer.class));

        BusinessException repeated = assertThrows(BusinessException.class, () ->
                eventManagementService.changeStatus(new ChangeRiskEventStatusCommand(
                        rejected.eventNo(), RiskEventStatus.HANDLED, "重复处置", operatorId,
                        "127.0.0.1", "repeat")));
        assertEquals(RiskErrorCode.INVALID_EVENT_TRANSITION, repeated.errorCode());
    }

    @Test
    void invalidTargetsAndEventWriteFailureAreFailClosed() {
        long operatorId = register("blacklist_failure_admin");
        assertThrows(BusinessException.class, () -> create(
                operatorId, "BLOCK_PRODUCT", RiskRuleScope.PRODUCT, "1", "/api/products/**"));
        assertThrows(BusinessException.class, () -> create(
                operatorId, "BLOCK_BAD_IP", RiskRuleScope.IP, "999.1.1.1", "/api/auth/login"));
        assertThrows(BusinessException.class, () -> create(
                operatorId, "BLOCK_QUERY", RiskRuleScope.USER, Long.toString(operatorId),
                "/api/orders?token=value"));

        create(operatorId, "BLOCK_WRITER", RiskRuleScope.USER,
                Long.toString(operatorId), "/api/fail-closed/**");
        RiskEventRepository failedRepository = new RiskEventRepository() {
            @Override
            public RiskEvent save(RiskEvent event) {
                throw new IllegalStateException("simulated event database outage");
            }

            @Override
            public Optional<RiskEvent> findByEventNoForUpdate(String eventNo) {
                return Optional.empty();
            }

            @Override
            public RiskEventSearchResult search(
                    RiskEventSearchCriteria criteria, int page, int size) {
                return new RiskEventSearchResult(List.of(), 0, 0);
            }
        };
        RiskEventWriterService failedWriter = new RiskEventWriterService(failedRepository, objectMapper);
        RiskRateLimitService service = service(failedWriter);
        assertThrows(RiskControlUnavailableException.class, () -> service.evaluate(
                new RiskRequestContext(operatorId, null, "GET", "/api/fail-closed/1",
                        "127.0.0.1", null)));
    }

    private Object changeAfterStart(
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

    private RiskRateLimitService service(RiskEventWriterService writer) {
        return new RiskRateLimitService(
                blacklistQueryService,
                rateLimitQueryService,
                (ruleId, subjectHash, limit, windowSeconds) ->
                        new RiskCounterDecision(true, 1, limit, Math.max(0, limit - 1), 0),
                writer);
    }

    private RiskRateLimitService service(
            RiskEventWriterService writer,
            OperationalMetrics metrics) {
        return new RiskRateLimitService(
                blacklistQueryService,
                rateLimitQueryService,
                (ruleId, subjectHash, limit, windowSeconds) ->
                        new RiskCounterDecision(true, 1, limit, Math.max(0, limit - 1), 0),
                writer,
                metrics);
    }

    private RiskBlacklistRuleItem create(
            long operatorId,
            String code,
            RiskRuleScope scope,
            String subjectValue,
            String path) {
        return managementService.create(new CreateRiskBlacklistRuleCommand(
                code, code, scope, 10, subjectValue, "*", path,
                RiskLevel.HIGH, RiskRuleStatus.ACTIVE, operatorId,
                "127.0.0.1", "blacklist-create"));
    }

    private long register(String username) {
        return registrationService.register(new RegisterUserCommand(
                username, "StrongPass123!", username)).id();
    }
}
