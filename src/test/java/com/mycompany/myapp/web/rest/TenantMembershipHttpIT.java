package com.mycompany.myapp.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.mycompany.myapp.IntegrationTest;
import com.mycompany.myapp.domain.Tenant;
import com.mycompany.myapp.domain.TenantMembership;
import com.mycompany.myapp.domain.User;
import com.mycompany.myapp.domain.enumeration.TenantRole;
import com.mycompany.myapp.multitenancy.TenantContext;
import com.mycompany.myapp.multitenancy.TenantSchemaNames;
import com.mycompany.myapp.repository.TenantMembershipRepository;
import com.mycompany.myapp.repository.TenantRepository;
import com.mycompany.myapp.repository.UserRepository;
import com.mycompany.myapp.security.AuthoritiesConstants;
import com.mycompany.myapp.security.SecurityUtils;
import com.mycompany.myapp.service.GeminiAnalysisService;
import com.mycompany.myapp.service.TenantProvisioningService;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
@AutoConfigureMockMvc
@TestPropertySource(properties = { "application.multitenancy.enabled=true", "spring.datasource.hikari.maximum-pool-size=5" })
class TenantMembershipHttpIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TenantProvisioningService provisioningService;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private TenantMembershipRepository membershipRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private GeminiAnalysisService geminiAnalysisService;

    private final List<UUID> tenantIds = new ArrayList<>();
    private final List<UUID> membershipIds = new ArrayList<>();
    private final List<Long> userIds = new ArrayList<>();

    @Test
    @Timeout(240)
    void userCannotAccessAnotherTenantThroughHeader() throws Exception {
        // Create two organizations with their own schemas.
        Tenant tenantA = provisioningService.createTenant("HTTP Isolation A " + UUID.randomUUID());
        tenantIds.add(tenantA.getId());

        Tenant tenantB = provisioningService.createTenant("HTTP Isolation B " + UUID.randomUUID());
        tenantIds.add(tenantB.getId());

        // Create two different users.
        User userA = createUser();
        User userB = createUser();

        // Each user belongs to only one organization.
        TenantMembership membershipA = membershipRepository.saveAndFlush(new TenantMembership(tenantA, userA, TenantRole.MEMBER));
        membershipIds.add(membershipA.getId());

        TenantMembership membershipB = membershipRepository.saveAndFlush(new TenantMembership(tenantB, userB, TenantRole.MEMBER));
        membershipIds.add(membershipB.getId());

        // Put distinct business data into the two schemas.
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            insertCompetitor(tenantA, 900001L, userA.getId(), "HTTP_ONLY_TENANT_A");

            insertCompetitor(tenantB, 900002L, userB.getId(), "HTTP_ONLY_TENANT_B");
        });

        // User A must see only organization A.
        String responseA = mockMvc
            .perform(
                get("/api/competitors")
                    .servletPath("/api/competitors")
                    .with(
                        jwt()
                            .jwt(token -> token.claim(SecurityUtils.USER_ID_CLAIM, userA.getId()))
                            .authorities(new SimpleGrantedAuthority(AuthoritiesConstants.USER))
                    )
            )
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

        assertThat(responseA).contains("HTTP_ONLY_TENANT_A").doesNotContain("HTTP_ONLY_TENANT_B");

        // User B must see only organization B.
        String responseB = mockMvc
            .perform(
                get("/api/competitors")
                    .servletPath("/api/competitors")
                    .with(
                        jwt()
                            .jwt(token -> token.claim(SecurityUtils.USER_ID_CLAIM, userB.getId()))
                            .authorities(new SimpleGrantedAuthority(AuthoritiesConstants.USER))
                    )
            )
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

        assertThat(responseB).contains("HTTP_ONLY_TENANT_B").doesNotContain("HTTP_ONLY_TENANT_A");

        // User A attempts to switch to B using X-Tenant-Id.
        MvcResult forgedRequest = mockMvc
            .perform(
                get("/api/competitors")
                    .servletPath("/api/competitors")
                    .header("X-Tenant-Id", tenantB.getId().toString())
                    .with(
                        jwt()
                            .jwt(token -> token.claim(SecurityUtils.USER_ID_CLAIM, userA.getId()))
                            .authorities(new SimpleGrantedAuthority(AuthoritiesConstants.USER))
                    )
            )
            .andReturn();

        int responseStatus = forgedRequest.getResponse().getStatus();

        // Both safe policies are acceptable:
        // 403: reject the forged tenant selection;
        // 200: ignore the header and retain tenant A.
        assertThat(responseStatus).isIn(200, 403);

        if (responseStatus == 200) {
            String body = forgedRequest.getResponse().getContentAsString();

            assertThat(body).contains("HTTP_ONLY_TENANT_A").doesNotContain("HTTP_ONLY_TENANT_B");
        }
    }

    private User createUser() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        User user = new User();
        user.setLogin("tenanthttp" + suffix);
        user.setPassword("x".repeat(60));
        user.setEmail("tenanthttp" + suffix + "@example.invalid");
        user.setActivated(true);
        user.setLangKey("en");

        user = userRepository.saveAndFlush(user);
        userIds.add(user.getId());

        return user;
    }

    private void insertCompetitor(Tenant tenant, Long competitorId, Long ownerId, String name) {
        String schema = TenantSchemaNames.validate(TenantSchemaNames.forTenant(tenant.getId()));

        jdbcTemplate.update(
            "INSERT INTO \"" + schema + "\".competitor " + "(id, competitor_name, is_active, owner_id) " + "VALUES (?, ?, true, ?)",
            competitorId,
            name,
            ownerId
        );
    }

    @AfterEach
    void cleanup() {
        TenantContext.clear();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            for (UUID membershipId : membershipIds) {
                membershipRepository.deleteById(membershipId);
            }

            membershipRepository.flush();

            for (UUID tenantId : tenantIds) {
                String schema = TenantSchemaNames.validate(TenantSchemaNames.forTenant(tenantId));

                jdbcTemplate.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");

                tenantRepository.deleteById(tenantId);
            }

            for (Long userId : userIds) {
                userRepository.deleteById(userId);
            }
        });

        membershipIds.clear();
        tenantIds.clear();
        userIds.clear();
        TenantContext.clear();
    }
}
