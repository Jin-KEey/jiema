package com.apistation.openapi.internal.infrastructure;

import com.apistation.openapi.api.OpenApiErrorCode;
import com.apistation.openapi.internal.application.ApiClientPrincipal;
import com.apistation.openapi.internal.application.CanonicalOpenApiRequest;
import com.apistation.openapi.internal.application.OpenApiAuthenticationException;
import com.apistation.openapi.internal.application.OpenApiRequestAuthenticator;
import com.apistation.openapi.internal.application.OpenApiRequestCanonicalizer;
import com.apistation.openapi.internal.application.SignedOpenApiRequest;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

final class ApiRequestSignatureFilter extends OncePerRequestFilter {

    static final String CLIENT_ID_HEADER = "X-Api-Client-Id";
    static final String TIMESTAMP_HEADER = "X-Api-Timestamp";
    static final String NONCE_HEADER = "X-Api-Nonce";
    static final String ALGORITHM_HEADER = "X-Api-Signature-Version";
    static final String SIGNATURE_HEADER = "X-Api-Signature";

    private static final Logger log = LoggerFactory.getLogger(ApiRequestSignatureFilter.class);
    private static final SimpleGrantedAuthority CLIENT_AUTHORITY =
            new SimpleGrantedAuthority("OPENAPI_CLIENT");

    private final OpenApiRequestAuthenticator authenticator;
    private final OpenApiSecurityErrorWriter errorWriter;
    private final int maximumBodyBytes;

    ApiRequestSignatureFilter(
            OpenApiRequestAuthenticator authenticator,
            OpenApiSecurityErrorWriter errorWriter,
            int maximumBodyBytes) {
        this.authenticator = authenticator;
        this.errorWriter = errorWriter;
        this.maximumBodyBytes = maximumBodyBytes;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Pragma", "no-cache");
        request.setAttribute(OpenApiRequestAttributes.START_NANOS, System.nanoTime());
        try {
            CachedBodyHttpServletRequest cached =
                    new CachedBodyHttpServletRequest(request, maximumBodyBytes);
            String clientId = singleHeader(request, CLIENT_ID_HEADER);
            String timestamp = singleHeader(request, TIMESTAMP_HEADER);
            String nonce = singleHeader(request, NONCE_HEADER);
            String algorithm = singleHeader(request, ALGORITHM_HEADER);
            String signature = singleHeader(request, SIGNATURE_HEADER);
            CanonicalOpenApiRequest canonical = OpenApiRequestCanonicalizer.canonicalize(
                    request.getMethod(),
                    pathWithoutContext(request),
                    request.getQueryString(),
                    cached.body(),
                    timestamp,
                    nonce,
                    clientId);
            cached.setAttribute(OpenApiRequestAttributes.REQUEST_HASH, canonical.requestHash());
            ApiClientPrincipal principal = authenticator.authenticate(new SignedOpenApiRequest(
                    clientId,
                    timestamp,
                    nonce,
                    algorithm,
                    signature,
                    request.getRemoteAddr(),
                    canonical));
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(new UsernamePasswordAuthenticationToken(
                    principal, null, List.of(CLIENT_AUTHORITY)));
            SecurityContextHolder.setContext(context);
            filterChain.doFilter(cached, response);
        } catch (RequestBodyTooLargeException exception) {
            log.warn("openapi_authentication_rejected reason=REQUEST_TOO_LARGE");
            errorWriter.write(response, OpenApiErrorCode.API_REQUEST_TOO_LARGE);
        } catch (OpenApiAuthenticationException exception) {
            log.warn("openapi_authentication_rejected reason={}", exception.reason());
            OpenApiErrorCode errorCode = exception.reason()
                    == OpenApiAuthenticationException.Reason.DEPENDENCY_UNAVAILABLE
                    ? OpenApiErrorCode.API_AUTHENTICATION_UNAVAILABLE
                    : OpenApiErrorCode.API_AUTHENTICATION_FAILED;
            errorWriter.write(response, errorCode);
        } catch (IllegalArgumentException exception) {
            log.warn("openapi_authentication_rejected reason=MALFORMED");
            errorWriter.write(response, OpenApiErrorCode.API_AUTHENTICATION_FAILED);
        }
    }

    private static String pathWithoutContext(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String context = request.getContextPath();
        if (context == null || context.isEmpty()) {
            return uri;
        }
        if (!uri.startsWith(context)) {
            throw new IllegalArgumentException("request path does not match context path");
        }
        return uri.substring(context.length());
    }

    private static String singleHeader(HttpServletRequest request, String name) {
        List<String> values = Collections.list(request.getHeaders(name));
        if (values.size() != 1) {
            throw new IllegalArgumentException("exactly one signing header is required");
        }
        return values.getFirst();
    }
}
