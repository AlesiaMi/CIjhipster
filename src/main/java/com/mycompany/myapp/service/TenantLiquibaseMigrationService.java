package com.mycompany.myapp.service;

import com.mycompany.myapp.multitenancy.TenantSchemaNames;
import java.util.UUID;
import javax.sql.DataSource;
import liquibase.exception.LiquibaseException;
import liquibase.integration.spring.SpringLiquibase;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;

@Service
public class TenantLiquibaseMigrationService {

    private final DataSource dataSource;
    private final ResourceLoader resourceLoader;

    public TenantLiquibaseMigrationService(DataSource dataSource, ResourceLoader resourceLoader) {
        this.dataSource = dataSource;
        this.resourceLoader = resourceLoader;
    }

    public void migrate(UUID tenantId) throws LiquibaseException {
        String schemaName = TenantSchemaNames.validate(TenantSchemaNames.forTenant(tenantId));

        SpringLiquibase liquibase = new SpringLiquibase();

        liquibase.setDataSource(dataSource);
        liquibase.setResourceLoader(resourceLoader);

        liquibase.setChangeLog("classpath:config/liquibase/tenant-master.xml");

        liquibase.setDefaultSchema(schemaName);
        liquibase.setLiquibaseSchema(schemaName);

        // Do not execute Faker sample-data changesets.
        liquibase.setContexts("tenant");

        liquibase.setShouldRun(true);
        liquibase.afterPropertiesSet();
    }
}
