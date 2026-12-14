package com.obsidiansecureshield.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.obsidiansecureshield.domain.Member;
import com.obsidiansecureshield.repository.MemberRepository;
import com.obsidiansecureshield.security.ApiKeyAuthenticationFilter;
import com.obsidiansecureshield.security.TokenService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.session.HttpSessionEventPublisher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    /**
     * CSRF protection is required only for the cookie/session flow. Bearer-token
     * and API-key calls cannot be forged by a browser, so they are exempt.
     */
    private static final String SESSION_FLOW_PREFIX = "/api/v1/session/";

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            TokenService tokenService,
                                            ApiKeyAuthenticationFilter apiKeyFilter,
                                            SecurityContextRepository securityContextRepository,
                                            @Value("${shield.cors.allowed-origins}") String allowedOrigins,
                                            ObjectMapper objectMapper) throws Exception {
        http
            .securityContext(context -> context.securityContextRepository(securityContextRepository))
            .cors(cors -> cors.configurationSource(corsConfigurationSource(allowedOrigins)))
            .csrf(csrf -> csrf
                .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                .requireCsrfProtectionMatcher(SecurityConfig::isCsrfProtected))
            .sessionManagement(session -> session
                .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                .sessionFixation(fixation -> fixation.changeSessionId())
                .maximumSessions(1)
                .maxSessionsPreventsLogin(false))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.GET, "/api/v1/auth/csrf").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/refresh").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/session/login").permitAll()
                // The provider has no user token; the HMAC signature is checked in the service.
                .requestMatchers(HttpMethod.POST, "/api/v1/payments/webhook").permitAll()
                // OpenAPI contract and Swagger UI are public documentation.
                .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs", "/v3/api-docs/**",
                    "/docs/openapi.yaml").permitAll()
                .requestMatchers("/api/v1/service/**").hasRole("SERVICE")
                .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/v1/members").hasAnyRole("LIBRARIAN", "ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/v1/members/*/fines/payments").hasAnyRole("LIBRARIAN", "ADMIN")
                .requestMatchers("/api/v1/**", "/api/v2/**").authenticated()
                .anyRequest().denyAll())
            .oauth2ResourceServer(oauth -> oauth
                .jwt(jwt -> jwt
                    .decoder(tokenService.decoder())
                    .jwtAuthenticationConverter(jwtAuthenticationConverter()))
                .authenticationEntryPoint((request, response, ex) ->
                    writeProblem(response, objectMapper, 401, "Unauthorized",
                        "A valid access token is required", request.getRequestURI())))
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((request, response, authEx) ->
                    writeProblem(response, objectMapper, 401, "Unauthorized",
                        "Authentication is required", request.getRequestURI()))
                .accessDeniedHandler((request, response, denied) ->
                    writeProblem(response, objectMapper, 403, "Forbidden",
                        "You do not have permission for this action", request.getRequestURI())))
            .headers(headers -> headers
                .contentTypeOptions(contentType -> { })
                .frameOptions(frame -> frame.deny())
                .httpStrictTransportSecurity(hsts -> hsts
                    .includeSubDomains(true)
                    .maxAgeInSeconds(31_536_000))
                .contentSecurityPolicy(csp -> csp
                    .policyDirectives("default-src 'none'; frame-ancestors 'none'; base-uri 'none'"))
                .referrerPolicy(referrer -> referrer
                    .policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                .cacheControl(cache -> { }))
            .addFilterBefore(apiKeyFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    /**
     * CSRF is required only for state-changing calls on the cookie/session flow.
     * Safe methods stay exempt, as the default Spring Security matcher does.
     */
    private static boolean isCsrfProtected(jakarta.servlet.http.HttpServletRequest request) {
        String method = request.getMethod();
        boolean stateChanging = !("GET".equals(method) || "HEAD".equals(method)
            || "TRACE".equals(method) || "OPTIONS".equals(method));
        return stateChanging && request.getRequestURI().startsWith(SESSION_FLOW_PREFIX);
    }

    /**
     * Swagger UI and the OpenAPI contract are public documentation. A relaxed
     * content security policy is needed so the UI scripts and styles load.
     */
    @Bean
    @org.springframework.core.annotation.Order(1)
    SecurityFilterChain docsSecurityFilterChain(HttpSecurity http) throws Exception {
        http
            .securityMatcher("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs", "/v3/api-docs/**",
                "/docs/openapi.yaml")
            .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .headers(headers -> headers
                .contentSecurityPolicy(csp -> csp
                    .policyDirectives("default-src 'self' 'unsafe-inline' 'unsafe-eval' data: blob:; "
                        + "img-src 'self' data:; font-src 'self' data:")));
        return http.build();
    }

    /**
     * Actuator has its own chain with HTTP Basic and ADMIN-only access; only
     * health and info stay public. No sessions, no CSRF token needed.
     */
    @Bean
    @org.springframework.core.annotation.Order(2)
    SecurityFilterChain actuatorSecurityFilterChain(HttpSecurity http) throws Exception {
        http
            .securityMatcher("/actuator/**")
            .authorizeHttpRequests(auth -> auth
                // Liveness and readiness probes live under /actuator/health.
                .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                .anyRequest().hasRole("ADMIN"))
            .httpBasic(org.springframework.security.config.Customizer.withDefaults())
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
        return http.build();
    }

    /**
     * Prevent Spring Boot from also registering the API key filter in the plain
     * servlet chain. It must run inside the security chain so the authenticated
     * SecurityContext is visible to authorization.
     */
    @Bean
    FilterRegistrationBean<ApiKeyAuthenticationFilter> apiKeyFilterRegistration(ApiKeyAuthenticationFilter filter) {
        FilterRegistrationBean<ApiKeyAuthenticationFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    UserDetailsService userDetailsService(MemberRepository memberRepository) {
        return username -> {
            Member member = memberRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("Unknown user"));
            return User.withUsername(member.getUsername())
                .password(member.getPasswordHash())
                .disabled(member.getStatus() != com.obsidiansecureshield.domain.MembershipStatus.ACTIVE)
                .authorities(new SimpleGrantedAuthority("ROLE_" + member.getRole().name()))
                .build();
        };
    }

    @Bean
    AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    @Bean
    org.springframework.security.web.context.SecurityContextRepository securityContextRepository() {
        return new org.springframework.security.web.context.DelegatingSecurityContextRepository(
            new org.springframework.security.web.context.RequestAttributeSecurityContextRepository(),
            new org.springframework.security.web.context.HttpSessionSecurityContextRepository());
    }

    @Bean
    org.springframework.security.core.session.SessionRegistry sessionRegistry() {
        return new org.springframework.security.core.session.SessionRegistryImpl();
    }

    @Bean
    HttpSessionEventPublisher httpSessionEventPublisher() {
        return new HttpSessionEventPublisher();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(
        @org.springframework.beans.factory.annotation.Value("${shield.cors.allowed-origins}") String origins) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(List.of(origins.split(",")));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-API-Key",
            "Idempotency-Key", "X-Correlation-Id", "X-XSRF-TOKEN", "X-TOTP-Code"));
        config.setExposedHeaders(List.of("X-Correlation-Id", "X-RateLimit-Remaining",
            "Deprecation", "Sunset", "X-API-Version"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }

    private JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName("roles");
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }

    private static void writeProblem(HttpServletResponse response, ObjectMapper mapper,
                                     int status, String title, String detail, String path) {
        try {
            response.setStatus(status);
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            mapper.writeValue(response.getOutputStream(), Map.of(
                "type", "about:blank",
                "title", title,
                "status", status,
                "detail", detail,
                "path", path,
                "timestamp", Instant.now().toString()));
        } catch (java.io.IOException ignored) {
            // response is already committed
        }
    }
}
