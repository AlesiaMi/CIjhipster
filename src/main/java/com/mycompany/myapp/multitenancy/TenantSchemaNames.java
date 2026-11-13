package com.mycompany.myapp.multitenancy;

import java.util.UUID;
import java.util.regex.Pattern;

public final class TenantSchemaNames {

    public static final String PUBLIC_SCHEMA = "public";

    private static final String PREFIX = "tenant_";

    private static final Pattern VALID_SCHEMA = Pattern.compile("tenant_[0-9a-f]{32}");

    private TenantSchemaNames() {}

    /**
     * Builds a deterministic PostgreSQL schema name.
     */
    public static String forTenant(UUID tenantId) {
        if (tenantId == null) {
            throw new IllegalArgumentException("Tenant ID must not be null");
        }

        return PREFIX + tenantId.toString().replace("-", "").toLowerCase();
    }

    /**
     * Maps Hibernate tenant identifier to a schema name.
     */
    public static String forIdentifier(String tenantIdentifier) {
        if (tenantIdentifier == null) {
            throw new IllegalArgumentException("Tenant identifier must not be null");
        }

        if (PUBLIC_SCHEMA.equals(tenantIdentifier)) {
            return PUBLIC_SCHEMA;
        }

        UUID tenantId = UUID.fromString(tenantIdentifier);

        return forTenant(tenantId);
    }

    /**
     * Validates a schema name before using it in SQL.
     */
    public static String validate(String schemaName) {
        if (schemaName == null || !VALID_SCHEMA.matcher(schemaName).matches()) {
            throw new IllegalArgumentException("Invalid tenant schema name: " + schemaName);
        }

        return schemaName;
    }
}
