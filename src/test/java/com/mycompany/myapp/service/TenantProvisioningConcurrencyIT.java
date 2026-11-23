package com.mycompany.myapp.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.mycompany.myapp.IntegrationTest;
import com.mycompany.myapp.domain.Tenant;
import com.mycompany.myapp.domain.enumeration.TenantStatus;
import com.mycompany.myapp.multitenancy.TenantContext;
import com.mycompany.myapp.multitenancy.TenantSchemaNames;
import com.mycompany.myapp.repository.TenantRepository;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@IntegrationTest
@TestPropertySource(properties = { "application.multitenancy.enabled=false", "spring.datasource.hikari.maximum-pool-size=5" })
class TenantProvisioningConcurrencyIT {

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
    void rejectsConcurrentProvisioningOfSameTenant() throws Exception {
        Tenant tenant = new Tenant("Concurrent Test " + UUID.randomUUID());
        tenant.markFailed("Test setup");

        tenant = tenantRepository.saveAndFlush(tenant);
        createdTenantId = tenant.getId();

        UUID tenantId = createdTenantId;

        CountDownLatch migrationStarted = new CountDownLatch(1);
        CountDownLatch releaseMigration = new CountDownLatch(1);

        doAnswer(invocation -> {
            migrationStarted.countDown();

            if (!releaseMigration.await(60, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting to release migration");
            }

            return null;
        })
            .when(migrationService)
            .migrate(tenantId);

        ExecutorService executor = Executors.newSingleThreadExecutor();

        try {
            Future<Tenant> firstRequest = executor.submit(() -> provisioningService.retryTenant(tenantId));

            assertThat(migrationStarted.await(30, TimeUnit.SECONDS)).isTrue();

            // The first request still holds the PostgreSQL lock.
            try {
                provisioningService.retryTenant(tenantId);
                throw new AssertionError("Expected 409 Conflict");
            } catch (ResponseStatusException exception) {
                assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            }

            releaseMigration.countDown();

            Tenant activated = firstRequest.get(90, TimeUnit.SECONDS);

            assertThat(activated.getStatus()).isEqualTo(TenantStatus.ACTIVE);

            assertThat(tenantRepository.findById(tenantId).orElseThrow().getStatus()).isEqualTo(TenantStatus.ACTIVE);

            verify(migrationService, times(1)).migrate(tenantId);
        } finally {
            releaseMigration.countDown();
            executor.shutdownNow();
            executor.awaitTermination(10, TimeUnit.SECONDS);
        }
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
