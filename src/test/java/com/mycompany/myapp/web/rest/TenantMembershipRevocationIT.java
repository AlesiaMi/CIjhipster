package com.mycompany.myapp.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import com.mycompany.myapp.repository.AuthorityRepository;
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
import java.util.Set;
import java.util.UUID;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@IntegrationTest
@AutoConfigureMockMvc
@TestPropertySource(properties = { "application.multitenancy.enabled=true", "spring.datasource.hikari.maximum-pool-size=5" })
class TenantMembershipRevocationIT {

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
    private AuthorityRepository authorityRepository;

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
    void revokingMembershipDisablesManagerAssignments() throws Exception {
        Tenant tenant = provisioningService.createTenant("Membership Revocation " + UUID.randomUUID());
        tenantId = tenant.getId();

        User manager = createUser(AuthoritiesConstants.MANAGER);
        User client = createUser(AuthoritiesConstants.USER);

        TenantMembership managerMembership = membershipRepository.saveAndFlush(new TenantMembership(tenant, manager, TenantRole.MANAGER));

        membershipIds.add(managerMembership.getId());

        TenantMembership clientMembership = membershipRepository.saveAndFlush(new TenantMembership(tenant, client, TenantRole.MEMBER));

        membershipIds.add(clientMembership.getId());

        ManagerAssignment assignment = new ManagerAssignment();
        assignment.setTenant(tenant);
        assignment.setManager(manager);
        assignment.setClientUser(client);
        assignment.setActive(true);

        ManagerPermission permission = new ManagerPermission();
        permission.setAssignment(assignment);
        permission.setPermission(ManagerPermissionType.VIEW);

        assignment.getPermissions().add(permission);

        assignment = assignmentRepository.saveAndFlush(assignment);
        assignmentId = assignment.getId();

        // Initial permission exists.
        assertThat(hasViewPermission(manager, client)).isTrue();

        String membershipsPath = "/api/admin/tenants/" + tenantId + "/memberships";

        // 1. Revoke client's membership.
        String revokeClientPath = membershipsPath + "/" + clientMembership.getId();

        mockMvc.perform(delete(revokeClientPath).servletPath(revokeClientPath).with(adminJwt())).andExpect(status().isNoContent());

        assertThat(membershipRepository.findById(clientMembership.getId()).orElseThrow().isActive()).isFalse();

        assertThat(hasViewPermission(manager, client)).isFalse();

        // 2. Add client back to the same organization.
        addMember(membershipsPath, client.getId(), TenantRole.MEMBER);

        assertThat(membershipRepository.findById(clientMembership.getId()).orElseThrow().isActive()).isTrue();

        // Old manager permission must remain disabled.
        assertThat(hasViewPermission(manager, client)).isFalse();

        // 3. Explicitly restore assignment for the next check.
        ManagerAssignment restored = assignmentRepository.findById(assignmentId).orElseThrow();

        restored.setActive(true);
        assignmentRepository.saveAndFlush(restored);

        assertThat(hasViewPermission(manager, client)).isTrue();

        // 4. Revoke the MANAGER himself.
        String revokeManagerPath = membershipsPath + "/" + managerMembership.getId();

        mockMvc.perform(delete(revokeManagerPath).servletPath(revokeManagerPath).with(adminJwt())).andExpect(status().isNoContent());

        assertThat(membershipRepository.findById(managerMembership.getId()).orElseThrow().isActive()).isFalse();

        assertThat(hasViewPermission(manager, client)).isFalse();

        // 5. Re-add manager: old permissions remain disabled.
        addMember(membershipsPath, manager.getId(), TenantRole.MANAGER);

        assertThat(membershipRepository.findById(managerMembership.getId()).orElseThrow().isActive()).isTrue();

        assertThat(hasViewPermission(manager, client)).isFalse();
    }

    private boolean hasViewPermission(User manager, User client) {
        return assignmentRepository.hasPermissionInTenant(tenantId, manager.getId(), client.getId(), ManagerPermissionType.VIEW);
    }

    private void addMember(String path, Long userId, TenantRole role) throws Exception {
        String body = """
        {
            "userId": %d,
            "role": "%s"
        }
        """.formatted(userId, role.name());

        mockMvc
            .perform(post(path).servletPath(path).contentType(MediaType.APPLICATION_JSON).content(body).with(adminJwt()))
            .andExpect(status().isCreated());
    }

    private RequestPostProcessor adminJwt() {
        return jwt()
            .jwt(token -> token.claim(SecurityUtils.USER_ID_CLAIM, 1L))
            .authorities(new SimpleGrantedAuthority(AuthoritiesConstants.ADMIN));
    }

    private User createUser(String authorityName) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        User user = new User();
        user.setLogin("revocation" + suffix);
        user.setPassword("x".repeat(60));
        user.setEmail("revocation" + suffix + "@example.invalid");
        user.setActivated(true);
        user.setLangKey("en");

        user.setAuthorities(Set.of(authorityRepository.findById(authorityName).orElseThrow()));

        user = userRepository.saveAndFlush(user);
        userIds.add(user.getId());

        return user;
    }

    @AfterEach
    void cleanup() {
        TenantContext.clear();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            if (assignmentId != null) {
                assignmentRepository.deleteById(assignmentId);
                assignmentRepository.flush();
            }

            for (UUID id : membershipIds) {
                membershipRepository.deleteById(id);
            }

            membershipRepository.flush();

            if (tenantId != null) {
                String schema = TenantSchemaNames.validate(TenantSchemaNames.forTenant(tenantId));

                jdbcTemplate.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");

                tenantRepository.deleteById(tenantId);
            }

            for (Long id : userIds) {
                userRepository.deleteById(id);
            }
        });

        assignmentId = null;
        tenantId = null;
        membershipIds.clear();
        userIds.clear();
        TenantContext.clear();
    }
}
