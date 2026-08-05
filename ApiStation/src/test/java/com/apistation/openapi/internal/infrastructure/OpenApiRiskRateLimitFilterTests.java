package com.apistation.openapi.internal.infrastructure;

import com.apistation.openapi.internal.application.ApiClientPrincipal;
import com.apistation.risk.api.RiskControlUnavailableException;
import com.apistation.risk.api.RiskGuardDecision;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.ObjectMapper;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenApiRiskRateLimitFilterTests {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void rejectedOpenApiRequestIsTraceableAndVisibleToTrafficLogging() throws Exception {
        authenticate();
        OpenApiRiskRateLimitFilter filter = new OpenApiRiskRateLimitFilter(context -> {
            assertEquals(88L, context.userId());
            assertEquals(99L, context.apiClientId());
            return RiskGuardDecision.reject(9, "REABCDEF1234567890ABCDEF1234567890");
        }, new OpenApiSecurityErrorWriter(new ObjectMapper()));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/open-api/v1/orders/secret-order");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertEquals(429, response.getStatus());
        assertEquals("9", response.getHeader("Retry-After"));
        assertEquals("REABCDEF1234567890ABCDEF1234567890",
                response.getHeader(OpenApiRiskRateLimitFilter.EVENT_HEADER));
        assertEquals("RISK_RATE_LIMIT_EXCEEDED",
                request.getAttribute(OpenApiRequestAttributes.BUSINESS_CODE));
        assertEquals(false, request.getAttribute(OpenApiRequestAttributes.BUSINESS_SUCCESS));
        assertTrue(response.getContentAsString().contains("RISK_RATE_LIMIT_EXCEEDED"));
    }

    @Test
    void unavailableOpenApiRiskControlFailsClosed() throws Exception {
        authenticate();
        OpenApiRiskRateLimitFilter filter = new OpenApiRiskRateLimitFilter(context -> {
            throw new RiskControlUnavailableException(new IllegalStateException("test"));
        }, new OpenApiSecurityErrorWriter(new ObjectMapper()));
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/open-api/v1/orders");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertEquals(503, response.getStatus());
        assertEquals("RISK_CONTROL_UNAVAILABLE",
                request.getAttribute(OpenApiRequestAttributes.BUSINESS_CODE));
        assertTrue(response.getContentAsString().contains("RISK_CONTROL_UNAVAILABLE"));
    }

    @Test
    void blacklistRejectionIsForbiddenAndRecordedForTrafficLogging() throws Exception {
        authenticate();
        OpenApiRiskRateLimitFilter filter = new OpenApiRiskRateLimitFilter(
                context -> RiskGuardDecision.rejectBlacklist(
                        "REABCDEF1234567890ABCDEF1234567890"),
                new OpenApiSecurityErrorWriter(new ObjectMapper()));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/open-api/v1/orders/1");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertEquals(403, response.getStatus());
        assertNull(response.getHeader("Retry-After"));
        assertEquals("RISK_BLACKLISTED",
                request.getAttribute(OpenApiRequestAttributes.BUSINESS_CODE));
        assertTrue(response.getContentAsString().contains("RISK_BLACKLISTED"));
    }

    private static void authenticate() {
        ApiClientPrincipal principal = new ApiClientPrincipal(99L, 88L, "client_test", 60);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, Set.of()));
    }
}
