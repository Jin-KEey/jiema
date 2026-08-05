package com.apistation.openapi.internal.infrastructure;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.servlet.HandlerMapping;

final class OpenApiRequestPathResolver {

    private static final String PING = "/open-api/v1/ping";
    private static final String PRODUCTS = "/open-api/v1/products";
    private static final String PRODUCT = "/open-api/v1/products/{skuCode}";
    private static final String ORDERS = "/open-api/v1/orders";
    private static final String ORDER = "/open-api/v1/orders/{orderNo}";
    private static final String MESSAGES = "/open-api/v1/orders/{orderNo}/messages";
    private static final String CANCEL = "/open-api/v1/orders/{orderNo}/cancel";
    private static final String BALANCE = "/open-api/v1/wallet/balance";
    private static final String UNMATCHED = "/open-api/unmatched";

    private OpenApiRequestPathResolver() {
    }

    static String resolve(HttpServletRequest request) {
        Object bestPattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (bestPattern instanceof String pattern
                && pattern.startsWith("/open-api/") && pattern.length() <= 512) {
            return pattern;
        }
        String path = pathWithoutContext(request);
        if (PING.equals(path) || PRODUCTS.equals(path) || ORDERS.equals(path)
                || BALANCE.equals(path)) {
            return path;
        }
        if (path.matches("/open-api/v1/products/[^/]+")) {
            return PRODUCT;
        }
        if (path.matches("/open-api/v1/orders/[^/]+/messages")) {
            return MESSAGES;
        }
        if (path.matches("/open-api/v1/orders/[^/]+/cancel")) {
            return CANCEL;
        }
        if (path.matches("/open-api/v1/orders/[^/]+")) {
            return ORDER;
        }
        return UNMATCHED;
    }

    private static String pathWithoutContext(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String context = request.getContextPath();
        if (context == null || context.isEmpty()) {
            return uri;
        }
        return uri.startsWith(context) ? uri.substring(context.length()) : UNMATCHED;
    }
}
