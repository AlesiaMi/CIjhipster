package com.mycompany.myapp.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.mycompany.myapp.IntegrationTest;
import com.mycompany.myapp.domain.Tenant;
import com.mycompany.myapp.multitenancy.TenantContext;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
@TestPropertySource(properties = { "application.multitenancy.enabled=false", "spring.datasource.hikari.maximum-pool-size=5" })
class GlobalTenantStatisticsIT {

    @Autowired
    private TenantProvisioningService provisioningService;

    @Autowired
    private GlobalTenantStatisticsService statisticsService;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private GeminiAnalysisService geminiAnalysisService;

    private final List<UUID> createdTenantIds = new ArrayList<>();

    @Test
    @Timeout(240)
    void aggregatesBusinessDataAcrossOrganizations() {
        var before = statisticsService.getStatistics();

        Tenant a = provisioningService.createTenant("Statistics Test A");
        createdTenantIds.add(a.getId());

        Tenant b = provisioningService.createTenant("Statistics Test B");
        createdTenantIds.add(b.getId());

        String schemaA = TenantSchemaNames.forTenant(a.getId());
        String schemaB = TenantSchemaNames.forTenant(b.getId());

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            addCompetitor(schemaA, 1001, "Company A");

            addCompetitor(schemaB, 1001, "Company B1");
            addCompetitor(schemaB, 1002, "Company B2");

            addSource(schemaA, 2001, 1001, "RSS");
            addSource(schemaB, 2001, 1001, "RSS");
            addSource(schemaB, 2002, 1002, "WEBSITE");
        });

        assertTenantForeignKeys(schemaA);
        assertTenantForeignKeys(schemaB);

        var after = statisticsService.getStatistics();

        assertThat(after.organizationsCount()).isEqualTo(before.organizationsCount() + 2);

        assertThat(after.competitorsCount()).isEqualTo(before.competitorsCount() + 3);

        assertThat(after.sourcesCount()).isEqualTo(before.sourcesCount() + 3);

        assertThat(after.rssCount()).isEqualTo(before.rssCount() + 2);

        assertThat(after.usersCount()).isEqualTo(before.usersCount());

        var statsA = after
            .organizations()
            .stream()
            .filter(s -> s.tenantId().equals(a.getId()))
            .findFirst()
            .orElseThrow();

        var statsB = after
            .organizations()
            .stream()
            .filter(s -> s.tenantId().equals(b.getId()))
            .findFirst()
            .orElseThrow();

        assertThat(statsA.competitorsCount()).isEqualTo(1);
        assertThat(statsA.sourcesCount()).isEqualTo(1);
        assertThat(statsA.rssCount()).isEqualTo(1);

        assertThat(statsB.competitorsCount()).isEqualTo(2);
        assertThat(statsB.sourcesCount()).isEqualTo(2);
        assertThat(statsB.rssCount()).isEqualTo(1);
    }

    private void addCompetitor(String schemaName, long id, String name) {
        String schema = TenantSchemaNames.validate(schemaName);

        jdbcTemplate.update(
            "INSERT INTO \"" + schema + "\".competitor (id, competitor_name, is_active) " + "VALUES (?, ?, true)",
            id,
            name
        );
    }

    private void addSource(String schemaName, long id, long competitorId, String type) {
        String schema = TenantSchemaNames.validate(schemaName);

        jdbcTemplate.update(
            "INSERT INTO \"" +
                schema +
                "\".data_source " +
                "(id, source_name, url, source_type, is_active, " +
                "created_at, competitor_id) " +
                "VALUES (?, ?, ?, ?, true, CURRENT_TIMESTAMP, ?)",
            id,
            "Source " + id,
            "https://example.com/" + id,
            type,
            competitorId
        );
    }

    private void assertTenantForeignKeys(String schema) {
        record ForeignKey(String name, String targetSchema, String targetTable) {}

        List<ForeignKey> foreignKeys = jdbcTemplate.query(
            """
            SELECT
                constraint_info.conname,
                target_namespace.nspname,
                target_table.relname
            FROM pg_constraint constraint_info
            JOIN pg_class source_table
                ON source_table.oid = constraint_info.conrelid
            JOIN pg_namespace source_namespace
                ON source_namespace.oid = source_table.relnamespace
            JOIN pg_class target_table
                ON target_table.oid = constraint_info.confrelid
            JOIN pg_namespace target_namespace
                ON target_namespace.oid = target_table.relnamespace
            WHERE constraint_info.contype = 'f'
            AND source_namespace.nspname = ?
            """,
            (rs, rowNum) -> new ForeignKey(rs.getString(1), rs.getString(2), rs.getString(3)),
            schema
        );

        assertThat(foreignKeys).isNotEmpty();

        for (ForeignKey fk : foreignKeys) {
            boolean valid = schema.equals(fk.targetSchema()) || ("public".equals(fk.targetSchema()) && "jhi_user".equals(fk.targetTable()));

            assertThat(valid).as("FK %s references %s.%s", fk.name(), fk.targetSchema(), fk.targetTable()).isTrue();
        }
    }

    @AfterEach
    void cleanup() {
        TenantContext.clear();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            for (UUID tenantId : createdTenantIds) {
                String schema = TenantSchemaNames.validate(TenantSchemaNames.forTenant(tenantId));

                jdbcTemplate.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");

                tenantRepository.deleteById(tenantId);
            }
        });

        createdTenantIds.clear();
        TenantContext.clear();
    }
}
