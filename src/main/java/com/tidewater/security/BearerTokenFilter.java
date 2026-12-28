package com.tidewater.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.UUID;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

final class BearerTokenFilter extends OncePerRequestFilter {
    private final String reviewer;
    private final String admin;
    private final UUID tenant;
    private final boolean demo;

    BearerTokenFilter(Environment env) {
        reviewer = env.getProperty("REVIEWER_API_TOKEN", "");
        admin = env.getProperty("ADMIN_API_TOKEN", "");
        String configuredTenant = env.getProperty("API_TENANT_ID", "");
        tenant = configuredTenant.isBlank() ? null : UUID.fromString(configuredTenant);
        demo = env.acceptsProfiles(Profiles.of("demo"));
        if (reviewer.isBlank() != admin.isBlank() || (!reviewer.isBlank() &&
                (reviewer.length() < 32 || admin.length() < 32 || reviewer.equals(admin) || tenant == null))) {
            throw new IllegalStateException("Configure distinct API tokens of at least 32 characters and API_TENANT_ID");
        }
        if (!demo && reviewer.isBlank()) {
            throw new IllegalStateException("REVIEWER_API_TOKEN and ADMIN_API_TOKEN are required outside demo profile");
        }
    }

    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        String authorization = request.getHeader("Authorization");
        TenantPrincipal principal = null;
        if (authorization != null) {
            String token = authorization.regionMatches(true, 0, "Bearer ", 0, 7) ? authorization.substring(7) : "";
            if (matches(admin, token)) principal = new TenantPrincipal(tenant, "ADMIN");
            else if (matches(reviewer, token)) principal = new TenantPrincipal(tenant, "REVIEWER");
            else {
                response.setHeader("WWW-Authenticate", "Bearer");
                response.sendError(401);
                return;
            }
        } else if (demo && (request.getMethod().equals("GET") || request.getMethod().equals("HEAD")
                || SecurityConfiguration.MEMBER_READS.matches(request))) {
            principal = new TenantPrincipal(TenantPrincipal.DEMO_TENANT_ID, "DEMO");
        }
        if (principal != null) {
            var authentication = new UsernamePasswordAuthenticationToken(principal, null,
                    List.of(new SimpleGrantedAuthority("ROLE_" + principal.role())));
            SecurityContextHolder.getContext().setAuthentication(authentication);
        }
        chain.doFilter(request, response);
    }

    private static boolean matches(String expected, String supplied) {
        return !expected.isBlank() && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8));
    }
}
