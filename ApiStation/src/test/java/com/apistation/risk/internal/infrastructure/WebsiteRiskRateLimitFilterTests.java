package com.apistation.risk.internal.infrastructure;

import com.apistation.auth.api.AuthenticatedUser;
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

class WebsiteRiskRateLimitFilterTests {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void rejectedWebsiteRequestCarriesRetryAndTraceHeaders() throws Exception {
        AuthenticatedUser user = new AuthenticatedUser(42L, "risk_user", "Risk", Set.of("USER"), 0L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, Set.of()));
        WebsiteRiskRateLimitFilter filter = new WebsiteRiskRateLimitFilter(context -> {
            assertEquals(42L, context.userId());
            assertEquals("/api/orders/private-value", context.requestPath());
            return RiskGuardDecision.reject(17, "RE1234567890ABCDEF1234567890ABCDEF");
        }, new ObjectMapper());
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/orders/private-value");
        request.setRemoteAddr("10.1.1.1");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(429, response.getStatus());
        assertEquals("17", response.getHeader("Retry-After"));
        assertEquals("RE1234567890ABCDEF1234567890ABCDEF",
                response.getHeader(WebsiteRiskRateLimitFilter.EVENT_HEADER));
        assertTrue(response.getContentAsString().contains("RISK_RATE_LIMIT_EXCEEDED"));
        assertNull(chain.getRequest());
    }

    @Test
    void unavailableWebsiteRiskControlFailsClosedAndAdminRecoveryPathIsExcluded() throws Exception {
        WebsiteRiskRateLimitFilter filter = new WebsiteRiskRateLimitFilter(context -> {
            throw new RiskControlUnavailableException(new IllegalStateException("test"));
        }, new ObjectMapper());
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertEquals(503, response.getStatus());
        assertTrue(response.getContentAsString().contains("RISK_CONTROL_UNAVAILABLE"));
        assertTrue(filter.shouldNotFilter(
                new MockHttpServletRequest("GET", "/admin-api/risk/rate-limit-rules")));
    }

    @Test
    void blacklistRejectionReturnsForbiddenWithoutRetryHeader() throws Exception {
        WebsiteRiskRateLimitFilter filter = new WebsiteRiskRateLimitFilter(
                context -> RiskGuardDecision.rejectBlacklist(
                        "RE1234567890ABCDEF1234567890ABCDEF"),
                new ObjectMapper());
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(
                new MockHttpServletRequest("GET", "/api/orders/1"),
                response,
                new MockFilterChain());

        assertEquals(403, response.getStatus());
        assertNull(response.getHeader("Retry-After"));
        assertTrue(response.getContentAsString().contains("RISK_BLACKLISTED"));
    }
}
