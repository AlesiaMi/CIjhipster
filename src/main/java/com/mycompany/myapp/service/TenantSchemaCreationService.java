package com.mycompany.myapp.service;

import com.mycompany.myapp.multitenancy.TenantSchemaNames;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TenantSchemaCreationService {

    private final JdbcTemplate jdbcTemplate;

    public TenantSchemaCreationService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void createSchema(UUID tenantId) {
        String schemaName = TenantSchemaNames.validate(TenantSchemaNames.forTenant(tenantId));

        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS \"" + schemaName + "\"");
    }
}
