package com.mycompany.myapp.config;

import com.mycompany.myapp.multitenancy.TenantIdentifierResolver;
import com.mycompany.myapp.multitenancy.TenantSchemaMapper;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.transaction.annotation.EnableTransactionManagement;

@Configuration
@EnableJpaRepositories({ "com.mycompany.myapp.repository" })
@EnableJpaAuditing(auditorAwareRef = "springSecurityAuditorAware")
@EnableTransactionManagement
public class DatabaseConfiguration {

    @Bean
    public HibernatePropertiesCustomizer tenantHibernatePropertiesCustomizer(
        TenantIdentifierResolver tenantIdentifierResolver,
        TenantSchemaMapper tenantSchemaMapper,
        ApplicationProperties applicationProperties
    ) {
        return hibernateProperties -> {
            if (!applicationProperties.getMultitenancy().isEnabled()) {
                return;
            }

            hibernateProperties.put("hibernate.tenant_identifier_resolver", tenantIdentifierResolver);

            hibernateProperties.put("hibernate.multi_tenant.schema_mapper", tenantSchemaMapper);
        };
    }
}
