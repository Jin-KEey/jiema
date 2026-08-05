package com.apistation.openapi.internal.infrastructure;

import com.apistation.common.api.response.ApiResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

@RestControllerAdvice
@ConditionalOnProperty(
        prefix = "apistation.openapi.traffic",
        name = "request-log-enabled",
        havingValue = "true")
class OpenApiResponseObservationAdvice implements ResponseBodyAdvice<Object> {

    @Override
    public boolean supports(
            MethodParameter returnType,
            Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(
            Object body,
            MethodParameter returnType,
            MediaType selectedContentType,
            Class<? extends HttpMessageConverter<?>> selectedConverterType,
            ServerHttpRequest request,
            ServerHttpResponse response) {
        if (body instanceof ApiResponse<?> apiResponse
                && request instanceof ServletServerHttpRequest servletRequest
                && isOpenApi(servletRequest)) {
            servletRequest.getServletRequest().setAttribute(
                    OpenApiRequestAttributes.BUSINESS_CODE, apiResponse.code());
            servletRequest.getServletRequest().setAttribute(
                    OpenApiRequestAttributes.BUSINESS_SUCCESS, apiResponse.success());
        }
        return body;
    }

    private static boolean isOpenApi(ServletServerHttpRequest request) {
        String contextPath = request.getServletRequest().getContextPath();
        String requestUri = request.getServletRequest().getRequestURI();
        String prefix = (contextPath == null ? "" : contextPath) + "/open-api/";
        return requestUri.startsWith(prefix);
    }
}
