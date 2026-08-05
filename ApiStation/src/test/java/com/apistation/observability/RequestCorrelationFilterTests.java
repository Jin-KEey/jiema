package com.apistation.observability;

import com.apistation.common.internal.web.RequestCorrelationFilter;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class RequestCorrelationFilterTests {

    @Test
    void requestIdIsAvailableDuringTheFilterChainAndClearedAfterwards() throws Exception {
        RequestCorrelationFilter filter = new RequestCorrelationFilter();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/test");
        request.addHeader(RequestCorrelationFilter.REQUEST_ID_HEADER, "test-request-123");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> requestIdInsideChain = new AtomicReference<>();

        filter.doFilter(
                request,
                response,
                (servletRequest, servletResponse) -> requestIdInsideChain.set(
                        MDC.get(RequestCorrelationFilter.REQUEST_ID_MDC_KEY)));

        assertEquals("test-request-123", requestIdInsideChain.get());
        assertEquals("test-request-123", response.getHeader(RequestCorrelationFilter.REQUEST_ID_HEADER));
        assertNull(MDC.get(RequestCorrelationFilter.REQUEST_ID_MDC_KEY));
    }
}
