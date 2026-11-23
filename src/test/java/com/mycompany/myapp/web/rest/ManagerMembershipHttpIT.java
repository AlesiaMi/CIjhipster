package com.mycompany.myapp.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.mycompany.myapp.IntegrationTest;
import com.mycompany.myapp.domain.ManagerAssignment;
import com.mycompany.myapp.domain.ManagerPermission;
import com.mycompany.myapp.domain.Tenant;
import com.mycompany.myapp.domain.TenantMembership;
import com.mycompany.myapp.domain.User;
import com.mycompany.myapp.domain.enumeration.ManagerPermissionType;
import com.mycompany.myapp.domain.enumeration.TenantRole;
import com.mycompany.myapp.multitenancy.TenantContext;
import com.mycompany.myapp.multitenancy.TenantSchemaNames;
import com.mycompany.myapp.repository.ManagerAssignmentRepository;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
@AutoConfigureMockMvc
@TestPropertySource(properties = { "application.multitenancy.enabled=true", "spring.datasource.hikari.maximum-pool-size=5" })
class ManagerMembershipHttpIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TenantProvisioningService provisioningService;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private TenantMembershipRepository membershipRepository;

    @Autowired
    private ManagerAssignmentRepository assignmentRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private GeminiAnalysisService geminiAnalysisService;

    private UUID tenantId;
    private Long assignmentId;

    private final List<UUID> membershipIds = new ArrayList<>();
    private final List<Long> userIds = new ArrayList<>();

    @Test
    @Timeout(240)
    void managerCanViewAssignedClientOnlyAndCannotEditWithoutPermission() throws Exception {
        Tenant tenant = provisioningService.createTenant("Manager HTTP Test " + UUID.randomUUID());
        tenantId = tenant.getId();

        User manager = createUser();
        User assignedClient = createUser();
        User otherClient = createUser();

        addMembership(tenant, manager, TenantRole.MANAGER);
        addMembership(tenant, assignedClient, TenantRole.MEMBER);
        addMembership(tenant, otherClient, TenantRole.MEMBER);

        // Manager receives only VIEW permission for assignedClient.
        ManagerAssignment assignment = new ManagerAssignment();
        assignment.setTenant(tenant);
        assignment.setManager(manager);
        assignment.setClientUser(assignedClient);
        assignment.setActive(true);

        ManagerPermission viewPermission = new ManagerPermission();
        viewPermission.setAssignment(assignment);
        viewPermission.setPermission(ManagerPermissionType.VIEW);

        assignment.getPermissions().add(viewPermission);

        assignment = assignmentRepository.saveAndFlush(assignment);
        assignmentId = assignment.getId();

        long assignedCompetitorId = 930001L;
        long otherCompetitorId = 930002L;

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            insertCompetitor(tenant, assignedCompetitorId, assignedClient.getId(), "MANAGER_ASSIGNED_CLIENT");

            insertCompetitor(tenant, otherCompetitorId, otherClient.getId(), "MANAGER_OTHER_CLIENT");
        });

        // Manager sees only the assigned client's data.
        String response = mockMvc
            .perform(get("/api/competitors").servletPath("/api/competitors").with(managerJwt(manager.getId())))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

        assertThat(response).contains("MANAGER_ASSIGNED_CLIENT").doesNotContain("MANAGER_OTHER_CLIENT");

        // Direct access to assigned competitor is allowed.
        mockMvc
            .perform(
                get("/api/competitors/{id}", assignedCompetitorId)
                    .servletPath("/api/competitors/" + assignedCompetitorId)
                    .with(managerJwt(manager.getId()))
            )
            .andExpect(status().isOk());

        // Direct access to another client's competitor is denied.
        mockMvc
            .perform(
                get("/api/competitors/{id}", otherCompetitorId)
                    .servletPath("/api/competitors/" + otherCompetitorId)
                    .with(managerJwt(manager.getId()))
            )
            .andExpect(status().isNotFound());

        // VIEW does not allow deletion.
        mockMvc
            .perform(
                delete("/api/competitors/{id}", assignedCompetitorId)
                    .servletPath("/api/competitors/" + assignedCompetitorId)
                    .with(managerJwt(manager.getId()))
            )
            .andExpect(status().isForbidden());

        // Revoke the manager's assignment.
        ManagerAssignment storedAssignment = assignmentRepository.findById(assignmentId).orElseThrow();

        storedAssignment.setActive(false);
        assignmentRepository.saveAndFlush(storedAssignment);

        // Access must disappear after revocation.
        mockMvc
            .perform(
                get("/api/competitors/{id}", assignedCompetitorId)
                    .servletPath("/api/competitors/" + assignedCompetitorId)
                    .with(managerJwt(manager.getId()))
            )
            .andExpect(status().isNotFound());

        // Restore assignment and grant edit permission.
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            ManagerAssignment editable = assignmentRepository.findOneWithRelationships(assignmentId).orElseThrow();

            editable.setActive(true);

            ManagerPermission editPermission = new ManagerPermission();
            editPermission.setAssignment(editable);
            editPermission.setPermission(ManagerPermissionType.COMPETITORS_EDIT);

            editable.getPermissions().add(editPermission);

            assignmentRepository.saveAndFlush(editable);
        });

        // Manager now has VIEW + COMPETITORS_EDIT.
        // Deletion must be allowed.
        mockMvc
            .perform(
                delete("/api/competitors/{id}", assignedCompetitorId)
                    .servletPath("/api/competitors/" + assignedCompetitorId)
                    .with(managerJwt(manager.getId()))
            )
            .andExpect(status().isNoContent());

        // Deleted competitor must no longer be accessible.
        mockMvc
            .perform(
                get("/api/competitors/{id}", assignedCompetitorId)
                    .servletPath("/api/competitors/" + assignedCompetitorId)
                    .with(managerJwt(manager.getId()))
            )
            .andExpect(status().isNotFound());
    }

    private RequestPostProcessor managerJwt(Long userId) {
        return jwt()
            .jwt(token -> token.claim(SecurityUtils.USER_ID_CLAIM, userId))
            .authorities(new SimpleGrantedAuthority(AuthoritiesConstants.MANAGER));
    }

    private User createUser() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        User user = new User();
        user.setLogin("managerhttp" + suffix);
        user.setPassword("x".repeat(60));
        user.setEmail("managerhttp" + suffix + "@example.invalid");
        user.setActivated(true);
        user.setLangKey("en");

        user = userRepository.saveAndFlush(user);
        userIds.add(user.getId());

        return user;
    }

    private void addMembership(Tenant tenant, User user, TenantRole role) {
        TenantMembership membership = membershipRepository.saveAndFlush(new TenantMembership(tenant, user, role));

        membershipIds.add(membership.getId());
    }

    private void insertCompetitor(Tenant tenant, long competitorId, Long ownerId, String name) {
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
            if (assignmentId != null) {
                assignmentRepository.deleteById(assignmentId);
                assignmentRepository.flush();
            }

            membershipRepository.deleteAllById(membershipIds);
            membershipRepository.flush();

            if (tenantId != null) {
                String schema = TenantSchemaNames.validate(TenantSchemaNames.forTenant(tenantId));

                jdbcTemplate.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");

                tenantRepository.deleteById(tenantId);
            }

            for (Long userId : userIds) {
                userRepository.deleteById(userId);
            }
        });

        assignmentId = null;
        tenantId = null;
        membershipIds.clear();
        userIds.clear();
        TenantContext.clear();
    }
}
