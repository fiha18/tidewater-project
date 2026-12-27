package com.tidewater.security;

import java.security.Principal;
import java.util.UUID;

/** Tenant identity is assigned by server configuration, never by request headers. */
public record TenantPrincipal(UUID tenantId, String role) implements Principal {
    public static final UUID DEMO_TENANT_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    @Override public String getName() { return tenantId.toString(); }
}
