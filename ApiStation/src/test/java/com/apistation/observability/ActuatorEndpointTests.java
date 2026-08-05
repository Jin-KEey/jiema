package com.apistation.observability;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
class ActuatorEndpointTests {

    private static final String REQUEST_ID_HEADER = "X-Request-Id";

    private final MockMvc mockMvc;

    @Autowired
    ActuatorEndpointTests(MockMvc mockMvc) {
        this.mockMvc = mockMvc;
    }

    @Test
    void healthEndpointIsUpWithoutExposingComponentDetails() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist())
                .andExpect(content().string(not(containsString("jdbc:"))))
                .andExpect(content().string(not(containsString("redis"))))
                .andExpect(content().string(not(containsString("password"))));
    }

    @Test
    void infoEndpointOnlyExposesSafeApplicationMetadata() throws Exception {
        mockMvc.perform(get("/actuator/info"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.app.name").value("ApiStation"))
                .andExpect(jsonPath("$.app.description").value("ApiStation 短信服务中转站"))
                .andExpect(jsonPath("$.app.version").value("0.0.1-SNAPSHOT"))
                .andExpect(jsonPath("$.app.java-version").value(21))
                .andExpect(content().string(not(containsString("DB_PASSWORD"))))
                .andExpect(content().string(not(containsString("REDIS_PASSWORD"))));
    }

    @Test
    void unexposedActuatorEndpointIsRejectedBySecurity() throws Exception {
        mockMvc.perform(get("/actuator/env"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
    }

    @Test
    void safeClientRequestIdIsReturnedAndMdcIsCleared() throws Exception {
        mockMvc.perform(get("/actuator/health")
                        .header(REQUEST_ID_HEADER, "client-request_123"))
                .andExpect(status().isOk())
                .andExpect(header().string(REQUEST_ID_HEADER, "client-request_123"));

        assertNull(MDC.get("requestId"));
    }

    @Test
    void unsafeClientRequestIdIsReplaced() throws Exception {
        mockMvc.perform(get("/actuator/health")
                        .header(REQUEST_ID_HEADER, "unsafe request id"))
                .andExpect(status().isOk())
                .andExpect(header().string(
                        REQUEST_ID_HEADER,
                        matchesPattern("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")));
    }
}
