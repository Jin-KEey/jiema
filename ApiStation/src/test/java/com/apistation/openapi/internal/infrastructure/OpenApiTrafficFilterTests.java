package com.apistation.openapi.internal.infrastructure;

import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.openapi.internal.application.ApiClientPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class OpenApiTrafficFilterTests {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void authenticatedRequestRecordsControlledBusinessOutcomeAndDuration() throws Exception {
        OperationalMetrics metrics = mock(OperationalMetrics.class);
        OpenApiTrafficFilter filter = new OpenApiTrafficFilter(null, null, null, metrics);
        authenticate();
        MockHttpServletRequest request = request();
        request.setAttribute(OpenApiRequestAttributes.BUSINESS_CODE, "ORDER_IDEMPOTENCY_CONFLICT");
        request.setAttribute(OpenApiRequestAttributes.BUSINESS_SUCCESS, false);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        ArgumentCaptor<Duration> duration = ArgumentCaptor.forClass(Duration.class);
        verify(metrics).recordOpenApiRequest(
                eq("FAILED"), eq("ORDER_IDEMPOTENCY_CONFLICT"), duration.capture());
        assertFalse(duration.getValue().isNegative());
        assertNotNull(chain.getRequest());
    }

    @Test
    void metricsFailureNeverChangesOpenApiResponse() throws Exception {
        OperationalMetrics metrics = mock(OperationalMetrics.class);
        doThrow(new IllegalStateException("simulated metrics outage"))
                .when(metrics).recordOpenApiRequest(any(), any(), any());
        OpenApiTrafficFilter filter = new OpenApiTrafficFilter(null, null, null, metrics);
        authenticate();
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request(), response, chain);

        assertEquals(200, response.getStatus());
        assertNotNull(chain.getRequest());
    }

    private static MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/open-api/orders");
        request.setAttribute(OpenApiRequestAttributes.START_NANOS, System.nanoTime() - 1_000_000);
        return request;
    }

    private static void authenticate() {
        ApiClientPrincipal principal = new ApiClientPrincipal(7L, 11L, "test-client", 60);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }
}
