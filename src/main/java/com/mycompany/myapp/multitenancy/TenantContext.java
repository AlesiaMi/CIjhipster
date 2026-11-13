package com.mycompany.myapp.multitenancy;

import java.util.UUID;

/**
 * Holds the tenant identifier for the current request or execution thread.
 */
public final class TenantContext {

    private static final ThreadLocal<String> CURRENT_TENANT = new ThreadLocal<>();

    private TenantContext() {}

    /**
     * Returns the current tenant identifier.
     *
     * When no tenant has been selected, public is used.
     */
    public static String getTenantIdentifier() {
        String tenantIdentifier = CURRENT_TENANT.get();

        return tenantIdentifier == null ? TenantSchemaNames.PUBLIC_SCHEMA : tenantIdentifier;
    }

    /**
     * Sets the current tenant using its UUID.
     */
    public static void setTenantId(UUID tenantId) {
        if (tenantId == null) {
            throw new IllegalArgumentException("Tenant ID must not be null");
        }

        CURRENT_TENANT.set(tenantId.toString());
    }

    /**
     * Indicates whether a tenant has explicitly been selected.
     */
    public static boolean hasTenant() {
        return CURRENT_TENANT.get() != null;
    }

    /**
     * Clears the tenant identifier from the current thread.
     */
    public static void clear() {
        CURRENT_TENANT.remove();
    }
}
