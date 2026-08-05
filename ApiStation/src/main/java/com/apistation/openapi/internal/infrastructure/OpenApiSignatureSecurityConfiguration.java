package com.apistation.openapi.internal.infrastructure;

import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.openapi.internal.application.OpenApiRequestAuthenticator;
import com.apistation.openapi.internal.application.ApiRateLimiter;
import com.apistation.openapi.internal.application.OpenApiRequestLogService;
import com.apistation.risk.api.RiskRequestGuard;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(
        prefix = "apistation.openapi.signature",
        name = "enabled",
        havingValue = "true")
class OpenApiSignatureSecurityConfiguration {

    @Bean
    @Order(1)
    SecurityFilterChain openApiSignatureSecurityFilterChain(
            HttpSecurity http,
            OpenApiRequestAuthenticator authenticator,
            OpenApiSignatureProperties properties,
            OpenApiTrafficProperties trafficProperties,
            ObjectProvider<ApiRateLimiter> rateLimiterProvider,
            ObjectProvider<RiskRequestGuard> riskRequestGuardProvider,
            OpenApiRequestLogService requestLogService,
            OperationalMetrics operationalMetrics,
            ObjectMapper objectMapper) throws Exception {
        OpenApiSecurityErrorWriter errorWriter = new OpenApiSecurityErrorWriter(objectMapper);
        ApiRequestSignatureFilter signatureFilter = new ApiRequestSignatureFilter(
                authenticator, errorWriter, properties.maxBodyBytes());
        ApiRateLimiter rateLimiter = trafficProperties.rateLimitEnabled()
                ? rateLimiterProvider.getIfAvailable()
                : null;
        if (trafficProperties.rateLimitEnabled() && rateLimiter == null) {
            throw new IllegalStateException("Open API rate limiter is not configured");
        }
        OpenApiTrafficFilter trafficFilter = new OpenApiTrafficFilter(
                rateLimiter,
                trafficProperties.requestLogEnabled() ? requestLogService : null,
                errorWriter,
                operationalMetrics);
        http
                .securityMatcher("/open-api/**")
                .csrf(AbstractHttpConfigurer::disable)
                .securityContext(context -> context
                        .securityContextRepository(new NullSecurityContextRepository())
                        .requireExplicitSave(true))
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(errorWriter)
                        .accessDeniedHandler(errorWriter))
                .authorizeHttpRequests(authorize -> authorize
                        .anyRequest().hasAuthority("OPENAPI_CLIENT"))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .addFilterAfter(signatureFilter, SecurityContextHolderFilter.class)
                .addFilterAfter(trafficFilter, ApiRequestSignatureFilter.class);
        RiskRequestGuard riskRequestGuard = riskRequestGuardProvider.getIfAvailable();
        if (riskRequestGuard != null) {
            http.addFilterAfter(
                    new OpenApiRiskRateLimitFilter(riskRequestGuard, errorWriter),
                    OpenApiTrafficFilter.class);
        }
        return http.build();
    }
}
