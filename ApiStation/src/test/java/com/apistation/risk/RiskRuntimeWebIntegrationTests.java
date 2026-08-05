package com.apistation.risk;

import com.apistation.risk.api.RiskLevel;
import com.apistation.risk.api.RiskRuleScope;
import com.apistation.risk.api.RiskRuleStatus;
import com.apistation.risk.internal.application.CreateRiskRateLimitRuleCommand;
import com.apistation.risk.internal.application.CreateRiskBlacklistRuleCommand;
import com.apistation.risk.internal.application.RiskBlacklistManagementService;
import com.apistation.risk.internal.application.RiskCounter;
import com.apistation.risk.internal.application.RiskCounterDecision;
import com.apistation.risk.internal.application.RiskRuleManagementService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest(properties = "apistation.risk.rate-limit.enabled=true")
@AutoConfigureMockMvc
@Import(RiskRuntimeWebIntegrationTests.CounterConfiguration.class)
@Sql(
        scripts = {"/sql/auth-registration-schema.sql", "/sql/risk-rate-limit-schema.sql"},
        executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class RiskRuntimeWebIntegrationTests {

    private final MockMvc mockMvc;
    private final RiskRuleManagementService managementService;
    private final RiskBlacklistManagementService blacklistManagementService;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    RiskRuntimeWebIntegrationTests(
            MockMvc mockMvc,
            RiskRuleManagementService managementService,
            RiskBlacklistManagementService blacklistManagementService,
            JdbcTemplate jdbcTemplate) {
        this.mockMvc = mockMvc;
        this.managementService = managementService;
        this.blacklistManagementService = blacklistManagementService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    void enabledRuntimeFilterLimitsAuthenticatedUserAndPersistsEventBefore429() throws Exception {
        long userId = register("risk_runtime_user");
        MockHttpSession session = login("risk_runtime_user");
        managementService.create(new CreateRiskRateLimitRuleCommand(
                "RUNTIME_USER_ME", "用户自查频率", RiskRuleScope.USER, 10,
                "GET", "/api/auth/me", 1, 60, RiskLevel.MEDIUM,
                RiskRuleStatus.ACTIVE, userId, "127.0.0.1", "runtime-rule-create"));

        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk());
        MvcResult rejected = mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(header().exists("X-Risk-Event-Id"))
                .andExpect(jsonPath("$.code").value("RISK_RATE_LIMIT_EXCEEDED"))
                .andReturn();

        String eventNo = rejected.getResponse().getHeader("X-Risk-Event-Id");
        assertNotNull(eventNo);
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from risk_event where event_no = ? and user_id = ?",
                Integer.class, eventNo, userId));
    }

    @Test
    void enabledRuntimeFilterRejectsBlacklistedUserBeforeCounterWithoutRetryHeader() throws Exception {
        long userId = register("risk_blacklist_runtime_user");
        MockHttpSession session = login("risk_blacklist_runtime_user");
        blacklistManagementService.create(new CreateRiskBlacklistRuleCommand(
                "RUNTIME_BLOCK_USER", "用户黑名单", RiskRuleScope.USER, 1,
                Long.toString(userId), "GET", "/api/auth/me", RiskLevel.HIGH,
                RiskRuleStatus.ACTIVE, userId, "127.0.0.1", "runtime-blacklist-create"));

        MvcResult rejected = mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Retry-After"))
                .andExpect(header().exists("X-Risk-Event-Id"))
                .andExpect(jsonPath("$.code").value("RISK_BLACKLISTED"))
                .andReturn();

        String eventNo = rejected.getResponse().getHeader("X-Risk-Event-Id");
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from risk_event
                where event_no = ? and user_id = ? and event_type = 'BLACKLIST_MATCHED'
                """, Integer.class, eventNo, userId));
    }

    private long register(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"StrongPass123!"}
                                """.formatted(username)))
                .andExpect(status().isCreated())
                .andReturn();
        Number userId = JsonPath.read(result.getResponse().getContentAsString(), "$.data.id");
        return userId.longValue();
    }

    private MockHttpSession login(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"StrongPass123!"}
                                """.formatted(username)))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertNotNull(session);
        return session;
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class CounterConfiguration {

        @Bean
        @Primary
        RiskCounter deterministicRiskCounter() {
            return new RiskCounter() {
                private final Map<Long, AtomicLong> counts = new ConcurrentHashMap<>();

                @Override
                public RiskCounterDecision acquire(
                        Long ruleId, String subjectHash, int limit, int windowSeconds) {
                    long observed = counts.computeIfAbsent(
                            ruleId, ignored -> new AtomicLong()).incrementAndGet();
                    return new RiskCounterDecision(
                            observed <= limit, observed, limit,
                            Math.max(0, limit - observed), windowSeconds);
                }
            };
        }
    }
}
