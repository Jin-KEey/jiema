package com.apistation.risk;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Sql(
        scripts = {"/sql/auth-registration-schema.sql", "/sql/risk-rate-limit-schema.sql"},
        executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class RiskAdminIntegrationTests {

    private static final String PASSWORD = "StrongPass123!";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    RiskAdminIntegrationTests(MockMvc mockMvc, JdbcTemplate jdbcTemplate) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    void adminCanManageRateLimitRulesWhileAuthenticationAndCsrfStayEnforced() throws Exception {
        mockMvc.perform(get("/admin-api/risk/rate-limit-rules"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"));

        register("risk_web_admin");
        grantAdmin("risk_web_admin");
        MockHttpSession session = login("risk_web_admin");
        String csrf = csrf(session);

        mockMvc.perform(post("/admin-api/risk/rate-limit-rules")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody()))
                .andExpect(status().isForbidden());

        MvcResult created = mockMvc.perform(post("/admin-api/risk/rate-limit-rules")
                        .session(session)
                        .header("X-CSRF-TOKEN", csrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.ruleCode").value("LOGIN_IP_RATE"))
                .andExpect(jsonPath("$.data.scope").value("IP"))
                .andExpect(jsonPath("$.data.version").value(0))
                .andReturn();
        Number ruleId = JsonPath.read(created.getResponse().getContentAsString(), "$.data.id");

        mockMvc.perform(get("/admin-api/risk/rate-limit-rules")
                        .session(session)
                        .param("keyword", "login")
                        .param("scope", "ip")
                        .param("status", "active"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].pathPattern").value("/api/auth/login"));

        mockMvc.perform(patch("/admin-api/risk/rate-limit-rules/{ruleId}/status", ruleId)
                        .session(session)
                        .header("X-CSRF-TOKEN", csrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "status": "DISABLED",
                                  "version": 0,
                                  "reason": "误判恢复演练"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISABLED"))
                .andExpect(jsonPath("$.data.version").value(1));

        mockMvc.perform(get("/admin-api/risk/events").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
        assertEquals(2, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operation like 'RISK_RATE_LIMIT_RULE_%' and result = 'SUCCESS'
                """, Integer.class));
    }

    @Test
    void adminCanManageHashedBlacklistAndResolveOpenEventWithCsrfAndAudit() throws Exception {
        register("blacklist_web_admin");
        grantAdmin("blacklist_web_admin");
        MockHttpSession session = login("blacklist_web_admin");
        String csrf = csrf(session);

        mockMvc.perform(post("/admin-api/risk/blacklist-rules")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(blacklistBody()))
                .andExpect(status().isForbidden());

        MvcResult created = mockMvc.perform(post("/admin-api/risk/blacklist-rules")
                        .session(session)
                        .header("X-CSRF-TOKEN", csrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(blacklistBody()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.ruleCode").value("BLOCK_TEST_IP"))
                .andExpect(jsonPath("$.data.subjectHash").value(
                        org.hamcrest.Matchers.matchesPattern("sha256:[0-9a-f]{64}")))
                .andExpect(jsonPath("$.data.subjectValue").doesNotExist())
                .andReturn();
        Number ruleId = JsonPath.read(created.getResponse().getContentAsString(), "$.data.id");

        mockMvc.perform(get("/admin-api/risk/blacklist-rules")
                        .session(session)
                        .param("keyword", "block")
                        .param("scope", "ip"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1));

        long operatorId = jdbcTemplate.queryForObject(
                "select id from sys_user where username = 'blacklist_web_admin'", Long.class);
        String eventNo = "RE0123456789ABCDEF0123456789ABCDEF";
        assertEquals(1, jdbcTemplate.update("""
                insert into risk_event (
                    event_no, rule_id, user_id, event_type, risk_level, action,
                    subject_type, subject_value, detail_json, client_ip, status,
                    created_at, updated_at)
                values (?, ?, ?, 'BLACKLIST_MATCHED', 'HIGH', 'REJECT',
                    'IP', ?, '{}', '127.0.0.1', 'OPEN', current_timestamp, current_timestamp)
                """, eventNo, ruleId.longValue(), operatorId,
                "sha256:" + "a".repeat(64)));

        String eventBody = """
                {"status":"HANDLED","remark":"人工确认并处置"}
                """;
        mockMvc.perform(patch("/admin-api/risk/events/{eventNo}/status", eventNo)
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(eventBody))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/admin-api/risk/events/{eventNo}/status", eventNo)
                        .session(session)
                        .header("X-CSRF-TOKEN", csrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(eventBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("HANDLED"))
                .andExpect(jsonPath("$.data.handledBy").value(operatorId))
                .andExpect(jsonPath("$.data.handleRemark").value("人工确认并处置"));
        mockMvc.perform(patch("/admin-api/risk/events/{eventNo}/status", eventNo)
                        .session(session)
                        .header("X-CSRF-TOKEN", csrf)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(eventBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RISK_INVALID_EVENT_TRANSITION"));

        assertEquals(2, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operation in ('RISK_BLACKLIST_RULE_CREATE', 'RISK_EVENT_HANDLE')
                  and result = 'SUCCESS'
                """, Integer.class));
        String audit = jdbcTemplate.queryForObject("""
                select detail_json from sys_operation_log
                where operation = 'RISK_BLACKLIST_RULE_CREATE' and result = 'SUCCESS'
                """, String.class);
        org.junit.jupiter.api.Assertions.assertFalse(audit.contains("010.020.030.040"));
    }

    private void register(String username) throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"%s"}
                                """.formatted(username, PASSWORD)))
                .andExpect(status().isCreated());
    }

    private MockHttpSession login(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"%s"}
                                """.formatted(username, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertNotNull(session);
        return session;
    }

    private String csrf(MockHttpSession session) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/auth/csrf").session(session))
                .andExpect(status().isOk())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private void grantAdmin(String username) {
        assertEquals(1, jdbcTemplate.update("""
                insert into sys_user_role (user_id, role_id, created_at)
                select u.id, r.id, current_timestamp
                from sys_user u join sys_role r on r.role_code = 'ADMIN'
                where u.username = ?
                """, username));
    }

    private static String createBody() {
        return """
                {
                  "ruleCode": "LOGIN_IP_RATE",
                  "ruleName": "登录 IP 频率",
                  "scope": "IP",
                  "priority": 10,
                  "httpMethod": "POST",
                  "pathPattern": "/api/auth/login",
                  "limit": 5,
                  "windowSeconds": 60,
                  "riskLevel": "HIGH",
                  "status": "ACTIVE"
                }
                """;
    }

    private static String blacklistBody() {
        return """
                {
                  "ruleCode": "BLOCK_TEST_IP",
                  "ruleName": "测试 IP 黑名单",
                  "scope": "IP",
                  "priority": 1,
                  "subjectValue": "010.020.030.040",
                  "httpMethod": "*",
                  "pathPattern": "/api/orders/**",
                  "riskLevel": "HIGH",
                  "status": "ACTIVE"
                }
                """;
    }
}
