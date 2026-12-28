package com.tidewater.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

@Configuration
@org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
public class SecurityConfiguration {
    private static final PathPatternRequestMatcher.Builder PATH = PathPatternRequestMatcher.withDefaults();
    static final RequestMatcher MEMBER_READS = new OrRequestMatcher(
            PATH.matcher(HttpMethod.POST, "/api/v1/members/lookup"),
            PATH.matcher(HttpMethod.POST, "/api/v1/members/search"),
            PATH.matcher(HttpMethod.POST, "/api/v1/worklists/search"));

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, Environment environment) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .requestCache(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .addFilterBefore(new BearerTokenFilter(environment), AnonymousAuthenticationFilter.class)
            .exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, exception) -> {
                response.setHeader("WWW-Authenticate", "Bearer");
                response.sendError(401);
            }))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.GET, "/", "/index.html", "/status", "/status.html", "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs", "/v3/api-docs/**", "/actuator/health", "/actuator/health/readiness", "/actuator/health/liveness").permitAll()
                .requestMatchers(HttpMethod.HEAD, "/", "/status", "/actuator/health", "/actuator/health/readiness").permitAll()
                .requestMatchers("/api/v1/ingestion/**", "/api/v1/ingest/**", "/api/v1/admin/**").hasRole("ADMIN")
                .requestMatchers(MEMBER_READS).hasAnyRole("DEMO", "REVIEWER", "ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/**").hasAnyRole("DEMO", "REVIEWER", "ADMIN")
                .requestMatchers(HttpMethod.HEAD, "/api/**").hasAnyRole("DEMO", "REVIEWER", "ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/v1/members/*/outcomes", "/api/v1/outcomes").hasAnyRole("REVIEWER", "ADMIN")
                .anyRequest().denyAll());
        return http.build();
    }
}
