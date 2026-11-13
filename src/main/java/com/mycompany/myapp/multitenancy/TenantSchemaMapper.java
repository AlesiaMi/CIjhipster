package com.mycompany.myapp.multitenancy;

import org.springframework.stereotype.Component;

/**
 * Maps a Hibernate tenant identifier to a PostgreSQL schema.
 */
@Component
public class TenantSchemaMapper implements org.hibernate.context.spi.TenantSchemaMapper<String> {

    @Override
    public String schemaName(String tenantIdentifier) {
        if (tenantIdentifier == null) {
            throw new IllegalArgumentException("Tenant identifier must not be null");
        }

        if (TenantSchemaNames.PUBLIC_SCHEMA.equals(tenantIdentifier)) {
            return TenantSchemaNames.PUBLIC_SCHEMA;
        }

        return TenantSchemaNames.validate(TenantSchemaNames.forIdentifier(tenantIdentifier));
    }
}
