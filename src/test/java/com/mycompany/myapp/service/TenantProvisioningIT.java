package com.mycompany.myapp.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.mycompany.myapp.IntegrationTest;
import com.mycompany.myapp.domain.Tenant;
import com.mycompany.myapp.domain.enumeration.TenantStatus;
import com.mycompany.myapp.multitenancy.TenantSchemaNames;
import com.mycompany.myapp.repository.TenantRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@IntegrationTest
@TestPropertySource(properties = { "application.multitenancy.enabled=false", "spring.datasource.hikari.maximum-pool-size=5" })
class TenantProvisioningIT {

    @MockitoBean
    private GeminiAnalysisService geminiAnalysisService;

    @Autowired
    private TenantProvisioningService provisioningService;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<UUID> createdTenantIds = new ArrayList<>();

    @Test
    @Timeout(180)
    void createsTwoActiveOrganizations() {
        Tenant first = provisioningService.createTenant("Test Organization A");
        createdTenantIds.add(first.getId());

        Tenant second = provisioningService.createTenant("Test Organization B");
        createdTenantIds.add(second.getId());

        assertThat(first.getId()).isNotEqualTo(second.getId());

        assertThat(first.getStatus()).isEqualTo(TenantStatus.ACTIVE);
        assertThat(second.getStatus()).isEqualTo(TenantStatus.ACTIVE);

        assertThat(first.getFailureReason()).isNull();
        assertThat(second.getFailureReason()).isNull();

        for (UUID tenantId : createdTenantIds) {
            String schema = TenantSchemaNames.forTenant(tenantId);

            assertThat(tableExists(schema, "competitor")).isTrue();
            assertThat(tableExists(schema, "news_item")).isTrue();
            assertThat(tableExists(schema, "analyst_profile")).isTrue();
            assertThat(tableExists(schema, "databasechangelog")).isTrue();
            assertThat(tableExists(schema, "databasechangeloglock")).isTrue();

            Tenant stored = tenantRepository.findById(tenantId).orElseThrow();

            assertThat(stored.getStatus()).isEqualTo(TenantStatus.ACTIVE);
            assertThat(stored.getSchemaName()).isEqualTo(schema);
        }
    }

    private boolean tableExists(String schema, String table) {
        Integer count = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM information_schema.tables " + "WHERE table_schema = ? AND table_name = ?",
            Integer.class,
            schema,
            table
        );

        return count != null && count == 1;
    }

    @AfterEach
    void cleanup() {
        for (UUID tenantId : createdTenantIds) {
            String schema = TenantSchemaNames.validate(TenantSchemaNames.forTenant(tenantId));

            jdbcTemplate.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");

            tenantRepository.deleteById(tenantId);
        }

        createdTenantIds.clear();
    }
}
