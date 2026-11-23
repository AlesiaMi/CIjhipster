package com.mycompany.myapp.multitenancy;

import static org.assertj.core.api.Assertions.assertThat;

import com.mycompany.myapp.IntegrationTest;
import com.mycompany.myapp.domain.Competitor;
import com.mycompany.myapp.domain.Tenant;
import com.mycompany.myapp.domain.enumeration.TenantStatus;
import com.mycompany.myapp.repository.CompetitorRepository;
import com.mycompany.myapp.repository.TenantRepository;
import com.mycompany.myapp.service.GeminiAnalysisService;
import com.mycompany.myapp.service.TenantProvisioningService;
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
@TestPropertySource(properties = { "application.multitenancy.enabled=true", "spring.datasource.hikari.maximum-pool-size=5" })
class TenantHibernateIsolationIT {

    @Autowired
    private TenantProvisioningService provisioningService;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private CompetitorRepository competitorRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private GeminiAnalysisService geminiAnalysisService;

    private final List<UUID> createdTenantIds = new ArrayList<>();

    @Test
    @Timeout(240)
    void isolatesBusinessDataBetweenOrganizations() {
        Tenant organizationA = provisioningService.createTenant("Isolation Test A");
        createdTenantIds.add(organizationA.getId());

        Tenant organizationB = provisioningService.createTenant("Isolation Test B");
        createdTenantIds.add(organizationB.getId());

        assertThat(organizationA.getStatus()).isEqualTo(TenantStatus.ACTIVE);

        assertThat(organizationB.getStatus()).isEqualTo(TenantStatus.ACTIVE);

        // Organization A: create one competitor.
        TenantContext.setTenantId(organizationA.getId());

        Competitor competitorA = new Competitor().competitorName("Company A").isActive(true);

        competitorRepository.saveAndFlush(competitorA);

        assertThat(competitorRepository.count()).isEqualTo(1);

        // Global tables must still be accessible.
        assertThat(tenantRepository.existsByIdAndStatus(organizationA.getId(), TenantStatus.ACTIVE)).isTrue();

        // Organization B must not see A's data.
        TenantContext.clear();
        TenantContext.setTenantId(organizationB.getId());

        assertThat(competitorRepository.count()).isZero();

        Competitor competitorB = new Competitor().competitorName("Company B").isActive(true);

        competitorRepository.saveAndFlush(competitorB);

        assertThat(competitorRepository.count()).isEqualTo(1);

        assertThat(competitorRepository.findAll().stream().map(Competitor::getCompetitorName)).containsExactly("Company B");

        // Switch back to A.
        TenantContext.clear();
        TenantContext.setTenantId(organizationA.getId());

        assertThat(competitorRepository.count()).isEqualTo(1);

        assertThat(competitorRepository.findAll().stream().map(Competitor::getCompetitorName)).containsExactly("Company A");
    }

    @AfterEach
    void cleanup() {
        TenantContext.clear();

        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        for (UUID tenantId : createdTenantIds) {
            String schema = TenantSchemaNames.validate(TenantSchemaNames.forTenant(tenantId));

            transaction.executeWithoutResult(status -> {
                jdbcTemplate.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");

                tenantRepository.deleteById(tenantId);
            });
        }

        createdTenantIds.clear();
        TenantContext.clear();
    }
}
