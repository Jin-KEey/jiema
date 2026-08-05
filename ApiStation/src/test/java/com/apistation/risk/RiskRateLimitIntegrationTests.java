package com.apistation.risk;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.risk.api.RiskControlUnavailableException;
import com.apistation.risk.api.RiskGuardDecision;
import com.apistation.risk.api.RiskLevel;
import com.apistation.risk.api.RiskRequestContext;
import com.apistation.risk.api.RiskRuleScope;
import com.apistation.risk.api.RiskRuleStatus;
import com.apistation.risk.internal.application.ChangeRiskRuleStatusCommand;
import com.apistation.risk.internal.application.CreateRiskRateLimitRuleCommand;
import com.apistation.risk.internal.application.RiskCounter;
import com.apistation.risk.internal.application.RiskCounterDecision;
import com.apistation.risk.internal.application.RiskEventQuery;
import com.apistation.risk.internal.application.RiskEventQueryService;
import com.apistation.risk.internal.application.RiskEventWriterService;
import com.apistation.risk.internal.application.RiskRateLimitRuleItem;
import com.apistation.risk.internal.application.RiskRateLimitService;
import com.apistation.risk.internal.application.RiskRuleManagementService;
import com.apistation.risk.internal.application.RiskRuleQueryService;
import com.apistation.risk.internal.application.UpdateRiskRateLimitRuleCommand;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Sql(
        scripts = {"/sql/auth-registration-schema.sql", "/sql/risk-rate-limit-schema.sql"},
        executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class RiskRateLimitIntegrationTests {

    private final UserRegistrationService registrationService;
    private final RiskRuleManagementService managementService;
    private final RiskRuleQueryService ruleQueryService;
    private final RiskEventWriterService eventWriterService;
    private final RiskEventQueryService eventQueryService;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    RiskRateLimitIntegrationTests(
            UserRegistrationService registrationService,
            RiskRuleManagementService managementService,
            RiskRuleQueryService ruleQueryService,
            RiskEventWriterService eventWriterService,
            RiskEventQueryService eventQueryService,
            JdbcTemplate jdbcTemplate) {
        this.registrationService = registrationService;
        this.managementService = managementService;
        this.ruleQueryService = ruleQueryService;
        this.eventWriterService = eventWriterService;
        this.eventQueryService = eventQueryService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    void ruleLifecycleUsesVersionedStateAndControlledAudit() {
        long operatorId = register("risk_rule_admin");
        RiskRateLimitRuleItem created = create(
                operatorId, "USER_ORDER_RATE", RiskRuleScope.USER,
                "/api/orders/**", 3, RiskRuleStatus.ACTIVE);

        assertEquals("USER_ORDER_RATE", ruleQueryService.get(created.id()).ruleCode());
        assertEquals(1, ruleQueryService.search(new com.apistation.risk.internal.application.RiskRuleQuery(
                "order", RiskRuleScope.USER, RiskRuleStatus.ACTIVE, 0, 20)).totalElements());

        RiskRateLimitRuleItem updated = managementService.update(new UpdateRiskRateLimitRuleCommand(
                created.id(), "用户订单频率", RiskRuleScope.USER, 10,
                "POST", "/api/orders/**", 5, 60, RiskLevel.HIGH,
                created.version(), "调整订单阈值", operatorId, "127.0.0.1", "risk-update"));
        assertEquals(1, updated.version());
        assertEquals(5, updated.limit());

        assertThrows(BusinessException.class, () -> managementService.changeStatus(
                new ChangeRiskRuleStatusCommand(
                        created.id(), RiskRuleStatus.DISABLED, created.version(),
                        "陈旧版本", operatorId, "127.0.0.1", "risk-stale")));
        RiskRateLimitRuleItem disabled = managementService.changeStatus(
                new ChangeRiskRuleStatusCommand(
                        created.id(), RiskRuleStatus.DISABLED, updated.version(),
                        "临时停用", operatorId, "127.0.0.1", "risk-disable"));
        assertEquals(RiskRuleStatus.DISABLED, disabled.status());
        assertEquals(2, disabled.version());

        assertEquals(3, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operator_id = ? and module = 'RISK' and result = 'SUCCESS'
                """, Integer.class, operatorId));
        String details = jdbcTemplate.queryForObject("""
                select detail_json from sys_operation_log
                where operation = 'RISK_RATE_LIMIT_RULE_UPDATE'
                """, String.class);
        assertTrue(details.contains("调整订单阈值"));
        assertFalse(details.toLowerCase().contains("password"));
    }

    @Test
    void allSupportedScopesLimitIndependentlyAndPersistTraceableRedactedEvents() {
        long operatorId = register("risk_scope_operator");
        create(operatorId, "USER_RATE", RiskRuleScope.USER, "/api/risk-user/**", 1, RiskRuleStatus.ACTIVE);
        create(operatorId, "IP_RATE", RiskRuleScope.IP, "/api/risk-ip/**", 1, RiskRuleStatus.ACTIVE);
        create(operatorId, "CLIENT_RATE", RiskRuleScope.API_CLIENT, "/open-api/risk-client/**", 1,
                RiskRuleStatus.ACTIVE);
        create(operatorId, "GLOBAL_RATE", RiskRuleScope.GLOBAL, "/api/risk-global/**", 1,
                RiskRuleStatus.ACTIVE);
        OperationalMetrics metrics = mock(OperationalMetrics.class);
        RiskRateLimitService service = service(new InMemoryCounter(), metrics);

        assertSecondRequestRejected(service, new RiskRequestContext(
                operatorId, null, "GET", "/api/risk-user/private-token", "10.0.0.1", "user-request"));
        assertSecondRequestRejected(service, new RiskRequestContext(
                null, null, "POST", "/api/risk-ip/login", "10.0.0.2", "ip-request"));
        assertSecondRequestRejected(service, new RiskRequestContext(
                operatorId, 7001L, "GET", "/open-api/risk-client/orders", "10.0.0.3", "client-request"));
        assertSecondRequestRejected(service, new RiskRequestContext(
                null, null, "GET", "/api/risk-global/health", "10.0.0.4", "global-request"));

        assertEquals(4, jdbcTemplate.queryForObject("select count(*) from risk_event", Integer.class));
        assertEquals(0, jdbcTemplate.queryForObject("""
                select count(*) from risk_event
                where subject_value not regexp '^sha256:[0-9a-f]{64}$'
                   or subject_value like '%10.0.0.%'
                   or detail_json like '%private-token%'
                """, Integer.class));
        assertEquals(4, eventQueryService.search(new RiskEventQuery(
                null, null, null, null, 0, 20)).totalElements());
        verify(metrics, times(4)).recordRiskRejection("RATE_LIMIT");
    }

    @Test
    void absentSubjectSkipsScopedRuleAndCounterFailureIsFailClosedWithoutEvent() {
        long operatorId = register("risk_failure_operator");
        create(operatorId, "MISSING_USER", RiskRuleScope.USER, "/api/risk-missing/**", 1,
                RiskRuleStatus.ACTIVE);
        RiskRateLimitService healthy = service(new InMemoryCounter());
        assertTrue(healthy.evaluate(new RiskRequestContext(
                null, null, "GET", "/api/risk-missing/value", "127.0.0.1", null)).allowed());

        create(operatorId, "FAILED_IP", RiskRuleScope.IP, "/api/risk-failure/**", 1,
                RiskRuleStatus.ACTIVE);
        OperationalMetrics metrics = mock(OperationalMetrics.class);
        RiskRateLimitService unavailable = service((ruleId, subjectHash, limit, window) -> {
            throw new IllegalStateException("simulated counter outage");
        }, metrics);
        assertThrows(RiskControlUnavailableException.class, () -> unavailable.evaluate(
                new RiskRequestContext(
                        null, null, "GET", "/api/risk-failure/value", "127.0.0.1", null)));
        assertEquals(0, jdbcTemplate.queryForObject("select count(*) from risk_event", Integer.class));
        verify(metrics).recordRiskUnavailable();
    }

    @Test
    void unsupportedScopeAndUnsafePatternAreRejected() {
        long operatorId = register("risk_invalid_operator");
        assertThrows(BusinessException.class, () -> create(
                operatorId, "PRODUCT_RATE", RiskRuleScope.PRODUCT,
                "/api/products/**", 1, RiskRuleStatus.ACTIVE));
        assertThrows(BusinessException.class, () -> create(
                operatorId, "QUERY_RATE", RiskRuleScope.IP,
                "/api/auth/login?secret=value", 1, RiskRuleStatus.ACTIVE));
        assertEquals(0, jdbcTemplate.queryForObject("select count(*) from risk_rule", Integer.class));
    }

    private RiskRateLimitService service(RiskCounter counter) {
        return new RiskRateLimitService(ruleQueryService, counter, eventWriterService);
    }

    private RiskRateLimitService service(RiskCounter counter, OperationalMetrics metrics) {
        return new RiskRateLimitService(
                null, ruleQueryService, counter, eventWriterService, metrics);
    }

    private void assertSecondRequestRejected(RiskRateLimitService service, RiskRequestContext context) {
        assertTrue(service.evaluate(context).allowed());
        RiskGuardDecision rejected = service.evaluate(context);
        assertFalse(rejected.allowed());
        assertTrue(rejected.retryAfterSeconds() > 0);
        assertTrue(rejected.eventNo().matches("RE[A-F0-9]{32}"));
    }

    private RiskRateLimitRuleItem create(
            long operatorId,
            String code,
            RiskRuleScope scope,
            String path,
            int limit,
            RiskRuleStatus status) {
        return managementService.create(new CreateRiskRateLimitRuleCommand(
                code, code, scope, 100, "*", path, limit, 60,
                RiskLevel.MEDIUM, status, operatorId, "127.0.0.1", "risk-create"));
    }

    private long register(String username) {
        return registrationService.register(new RegisterUserCommand(
                username, "StrongPass123!", username)).id();
    }

    private static final class InMemoryCounter implements RiskCounter {

        private final Map<Long, AtomicLong> counts = new ConcurrentHashMap<>();

        @Override
        public RiskCounterDecision acquire(Long ruleId, String subjectHash, int limit, int windowSeconds) {
            long observed = counts.computeIfAbsent(ruleId, ignored -> new AtomicLong()).incrementAndGet();
            return new RiskCounterDecision(
                    observed <= limit, observed, limit, Math.max(0, limit - observed), windowSeconds);
        }
    }
}
