package com.mycompany.myapp.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.mycompany.myapp.IntegrationTest;
import com.mycompany.myapp.domain.Tenant;
import com.mycompany.myapp.domain.TenantMembership;
import com.mycompany.myapp.domain.User;
import com.mycompany.myapp.multitenancy.TenantContext;
import com.mycompany.myapp.multitenancy.TenantSchemaNames;
import com.mycompany.myapp.repository.AuthorityRepository;
import com.mycompany.myapp.repository.TenantMembershipRepository;
import com.mycompany.myapp.repository.TenantRepository;
import com.mycompany.myapp.repository.UserRepository;
import com.mycompany.myapp.security.AuthoritiesConstants;
import com.mycompany.myapp.security.SecurityUtils;
import com.mycompany.myapp.service.GeminiAnalysisService;
import com.mycompany.myapp.service.TenantProvisioningService;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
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
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
@AutoConfigureMockMvc
@TestPropertySource(properties = { "application.multitenancy.enabled=true", "spring.datasource.hikari.maximum-pool-size=7" })
class TenantMembershipConcurrencyIT {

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
    private AuthorityRepository authorityRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private GeminiAnalysisService geminiAnalysisService;

    private final List<UUID> tenantIds = new ArrayList<>();
    private Long createdUserId;

    @Test
    @Timeout(240)
    void concurrentAssignmentsAllowOnlyOneOrganization() throws Exception {
        Tenant tenantA = provisioningService.createTenant("Concurrency A " + UUID.randomUUID());
        tenantIds.add(tenantA.getId());

        Tenant tenantB = provisioningService.createTenant("Concurrency B " + UUID.randomUUID());
        tenantIds.add(tenantB.getId());

        User user = createUser();

        String pathA = "/api/admin/tenants/" + tenantA.getId() + "/memberships";

        String pathB = "/api/admin/tenants/" + tenantB.getId() + "/memberships";

        String body = """
        {
            "userId": %d,
            "role": "MEMBER"
        }
        """.formatted(user.getId());

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<Integer> requestA = executor.submit(() -> addMember(pathA, body, ready, start));

            Future<Integer> requestB = executor.submit(() -> addMember(pathB, body, ready, start));

            // Wait until both request threads are ready.
            assertThat(ready.await(20, TimeUnit.SECONDS)).isTrue();

            // Release both requests at the same time.
            start.countDown();

            int statusA = requestA.get(90, TimeUnit.SECONDS);

            int statusB = requestB.get(90, TimeUnit.SECONDS);

            // Exactly one request must succeed.
            // The other must receive 409 Conflict.
            assertThat(List.of(statusA, statusB)).containsExactlyInAnyOrder(201, 409);

            List<TenantMembership> membershipsA = membershipRepository.findAllByTenantIdWithUser(tenantA.getId());

            List<TenantMembership> membershipsB = membershipRepository.findAllByTenantIdWithUser(tenantB.getId());

            long activeCount =
                membershipsA
                    .stream()
                    .filter(TenantMembership::isActive)
                    .filter(m -> m.getUser().getId().equals(createdUserId))
                    .count() +
                membershipsB
                    .stream()
                    .filter(TenantMembership::isActive)
                    .filter(m -> m.getUser().getId().equals(createdUserId))
                    .count();

            assertThat(activeCount).isEqualTo(1);

            // Verify that the successful request owns
            // the only active membership.
            if (statusA == 201) {
                assertThat(membershipsA).anyMatch(m -> m.isActive() && m.getUser().getId().equals(createdUserId));
            } else {
                assertThat(membershipsB).anyMatch(m -> m.isActive() && m.getUser().getId().equals(createdUserId));
            }
        } finally {
            start.countDown();
            executor.shutdownNow();
            executor.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    private int addMember(String path, String body, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();

        if (!start.await(30, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Concurrent test start timeout");
        }

        return mockMvc
            .perform(
                post(path)
                    .servletPath(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body)
                    .with(
                        jwt()
                            .jwt(token -> token.claim(SecurityUtils.USER_ID_CLAIM, 1L))
                            .authorities(new SimpleGrantedAuthority(AuthoritiesConstants.ADMIN))
                    )
            )
            .andReturn()
            .getResponse()
            .getStatus();
    }

    private User createUser() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        User user = new User();

        user.setLogin("concurrent" + suffix);
        user.setPassword("x".repeat(60));
        user.setEmail("concurrent" + suffix + "@example.invalid");
        user.setActivated(true);
        user.setLangKey("en");

        user.setAuthorities(Set.of(authorityRepository.findById(AuthoritiesConstants.USER).orElseThrow()));

        user = userRepository.saveAndFlush(user);
        createdUserId = user.getId();

        return user;
    }

    @AfterEach
    void cleanup() {
        TenantContext.clear();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            // Remove memberships before tenants.
            for (UUID tenantId : tenantIds) {
                List<TenantMembership> memberships = membershipRepository.findAllByTenantIdWithUser(tenantId);

                membershipRepository.deleteAll(memberships);
            }

            membershipRepository.flush();

            for (UUID tenantId : tenantIds) {
                String schema = TenantSchemaNames.validate(TenantSchemaNames.forTenant(tenantId));

                jdbcTemplate.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");

                tenantRepository.deleteById(tenantId);
            }

            if (createdUserId != null) {
                userRepository.deleteById(createdUserId);
            }
        });

        tenantIds.clear();
        createdUserId = null;
        TenantContext.clear();
    }
}
