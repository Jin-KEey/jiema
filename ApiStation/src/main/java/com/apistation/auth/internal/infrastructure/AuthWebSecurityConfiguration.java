package com.apistation.auth.internal.infrastructure;

import com.apistation.auth.api.AuthenticatedRequestFilterProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.util.matcher.RequestMatcher;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableMethodSecurity
class AuthWebSecurityConfiguration {

    private static final String REGISTRATION_PATH = "/api/auth/register";
    private static final String LOGIN_PATH = "/api/auth/login";
    private static final RequestMatcher REGISTRATION_POST = postMatcher(REGISTRATION_PATH);
    private static final RequestMatcher LOGIN_POST = postMatcher(LOGIN_PATH);

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    SessionAuthenticationStrategy sessionAuthenticationStrategy() {
        return new ChangeSessionIdAuthenticationStrategy();
    }

    @Bean
    SecurityFilterChain authSecurityFilterChain(
            HttpSecurity http,
            SecurityContextRepository securityContextRepository,
            ApiSecurityErrorHandler securityErrorHandler,
            AuthenticatedUserSessionFilter authenticatedUserSessionFilter,
            ObjectProvider<AuthenticatedRequestFilterProvider> authenticatedFilterProviders) throws Exception {
        http
                .csrf(csrf -> csrf.ignoringRequestMatchers(REGISTRATION_POST, LOGIN_POST))
                .securityContext(context -> context
                        .securityContextRepository(securityContextRepository)
                        .requireExplicitSave(true))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(securityErrorHandler)
                        .accessDeniedHandler(securityErrorHandler))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.POST, REGISTRATION_PATH, LOGIN_PATH).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll()
                        .requestMatchers(
                                HttpMethod.GET,
                                "/actuator/health",
                                "/actuator/health/**",
                                "/actuator/info").permitAll()
                        .requestMatchers(
                                HttpMethod.GET,
                                "/actuator/metrics",
                                "/actuator/metrics/**").hasRole("ADMIN")
                        .requestMatchers(
                                HttpMethod.GET,
                                "/v3/api-docs",
                                "/v3/api-docs/**",
                                "/swagger-ui.html",
                                "/swagger-ui/**").permitAll()
                        .requestMatchers("/admin-api/**").hasRole("ADMIN")
                        .requestMatchers("/api/**").authenticated()
                        .requestMatchers("/open-api/**").denyAll()
                        .requestMatchers("/error").permitAll()
                        .anyRequest().denyAll())
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .addFilterAfter(authenticatedUserSessionFilter, SecurityContextHolderFilter.class);
        for (AuthenticatedRequestFilterProvider provider : authenticatedFilterProviders) {
            http.addFilterAfter(
                    provider.authenticatedRequestFilter(),
                    AuthenticatedUserSessionFilter.class);
        }
        return http.build();
    }

    private static RequestMatcher postMatcher(String path) {
        return request -> HttpMethod.POST.name().equals(request.getMethod())
                && (request.getContextPath() + path).equals(request.getRequestURI());
    }
}
