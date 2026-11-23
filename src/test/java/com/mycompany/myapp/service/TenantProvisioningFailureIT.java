package com.mycompany.myapp.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.mycompany.myapp.IntegrationTest;
import com.mycompany.myapp.domain.Tenant;
import com.mycompany.myapp.domain.enumeration.TenantStatus;
import com.mycompany.myapp.multitenancy.TenantContext;
import com.mycompany.myapp.multitenancy.TenantSchemaNames;
import com.mycompany.myapp.repository.TenantRepository;
import java.util.UUID;
import liquibase.exception.LiquibaseException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@IntegrationTest
@TestPropertySource(properties = { "application.multitenancy.enabled=false", "spring.datasource.hikari.maximum-pool-size=5" })
class TenantProvisioningFailureIT {

    @Autowired
    private TenantProvisioningService provisioningService;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private TenantLiquibaseMigrationService migrationService;

    @MockitoBean
    private GeminiAnalysisService geminiAnalysisService;

    private UUID createdTenantId;

    @Test
    @Timeout(180)
    void failedProvisioningCanBeRetried() throws Exception {
        String name = "Retry Test " + UUID.randomUUID();

        // Simulate migration failure on first attempt.
        doThrow(new LiquibaseException("Simulated migration failure")).doNothing().when(migrationService).migrate(any(UUID.class));

        assertThatThrownBy(() -> provisioningService.createTenant(name)).isInstanceOf(ResponseStatusException.class);

        Tenant failedTenant = tenantRepository
            .findAll()
            .stream()
            .filter(t -> name.equals(t.getName()))
            .findFirst()
            .orElseThrow();

        createdTenantId = failedTenant.getId();

        assertThat(failedTenant.getStatus()).isEqualTo(TenantStatus.FAILED);

        assertThat(failedTenant.getFailureReason()).contains("Simulated migration failure");

        // Retry: the mocked migration now succeeds.
        Tenant recovered = provisioningService.retryTenant(createdTenantId);

        assertThat(recovered.getStatus()).isEqualTo(TenantStatus.ACTIVE);

        assertThat(recovered.getFailureReason()).isNull();

        Tenant stored = tenantRepository.findById(createdTenantId).orElseThrow();

        assertThat(stored.getStatus()).isEqualTo(TenantStatus.ACTIVE);

        // An already ACTIVE tenant must not be reprovisioned.
        assertThatThrownBy(() -> provisioningService.retryTenant(createdTenantId)).isInstanceOf(ResponseStatusException.class);

        verify(migrationService, times(2)).migrate(createdTenantId);
    }

    @AfterEach
    void cleanup() {
        TenantContext.clear();

        if (createdTenantId == null) {
            return;
        }

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            String schema = TenantSchemaNames.validate(TenantSchemaNames.forTenant(createdTenantId));

            jdbcTemplate.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");

            tenantRepository.deleteById(createdTenantId);
        });

        createdTenantId = null;
    }
}
