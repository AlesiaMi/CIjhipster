package com.mycompany.myapp.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.mycompany.myapp.multitenancy.TenantContext;
import com.mycompany.myapp.multitenancy.TenantSchemaNames;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.task.TaskExecutionProperties;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

class TenantAsyncContextTest {

    @Test
    void propagatesTenantAndCleansWorkerThread() throws Exception {
        AsyncConfiguration configuration = new AsyncConfiguration(new TaskExecutionProperties());

        ThreadPoolTaskExecutor executor = (ThreadPoolTaskExecutor) configuration.analysisExecutor();

        try {
            UUID tenantA = UUID.randomUUID();
            UUID tenantB = UUID.randomUUID();

            TenantContext.setTenantId(tenantA);

            String resultA = executor.submit((Callable<String>) TenantContext::getTenantIdentifier).get(10, TimeUnit.SECONDS);

            assertThat(resultA).isEqualTo(tenantA.toString());

            TenantContext.setTenantId(tenantB);

            String resultB = executor.submit((Callable<String>) TenantContext::getTenantIdentifier).get(10, TimeUnit.SECONDS);

            assertThat(resultB).isEqualTo(tenantB.toString());

            // A task without a tenant must not inherit A or B.
            TenantContext.clear();

            String resultWithoutTenant = executor.submit((Callable<String>) TenantContext::getTenantIdentifier).get(10, TimeUnit.SECONDS);

            assertThat(resultWithoutTenant).isEqualTo(TenantSchemaNames.PUBLIC_SCHEMA);
        } finally {
            TenantContext.clear();
            executor.shutdown();
        }
    }
}
