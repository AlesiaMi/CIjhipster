package com.mycompany.myapp.web.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
class TenantMembershipAdminHttpIT {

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
    private final List<UUID> membershipIds = new ArrayList<>();
    private final List<Long> userIds = new ArrayList<>();

    @Test
    @Timeout(240)
    void adminCanAssignRevokeAndReassignUser() throws Exception {
        Tenant tenantA = provisioningService.createTenant("Membership API A " + UUID.randomUUID());
        tenantIds.add(tenantA.getId());

        Tenant tenantB = provisioningService.createTenant("Membership API B " + UUID.randomUUID());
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

        // 1. Global ADMIN assigns user to organization A.
        mockMvc
            .perform(post(pathA).servletPath(pathA).contentType(MediaType.APPLICATION_JSON).content(body).with(adminJwt()))
            .andExpect(status().isCreated());

        TenantMembership membershipA = membershipRepository.findOneByTenant_IdAndUser_Id(tenantA.getId(), user.getId()).orElseThrow();

        membershipIds.add(membershipA.getId());

        assertThat(membershipA.isActive()).isTrue();

        // 2. ADMIN can list members without TenantMembership.
        String members = mockMvc
            .perform(get(pathA).servletPath(pathA).with(adminJwt()))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

        assertThat(members).contains(user.getLogin());

        // 3. USER cannot access the administrative API.
        mockMvc.perform(get(pathA).servletPath(pathA).with(userJwt(user.getId()))).andExpect(status().isForbidden());

        // 4. USER can access business API after assignment.
        mockMvc.perform(get("/api/competitors").servletPath("/api/competitors").with(userJwt(user.getId()))).andExpect(status().isOk());

        // 5. Duplicate active assignment must be rejected.
        mockMvc
            .perform(post(pathA).servletPath(pathA).contentType(MediaType.APPLICATION_JSON).content(body).with(adminJwt()))
            .andExpect(status().isConflict());

        // 6. User cannot be active in two organizations.
        mockMvc
            .perform(post(pathB).servletPath(pathB).contentType(MediaType.APPLICATION_JSON).content(body).with(adminJwt()))
            .andExpect(status().isConflict());

        // 7. ADMIN revokes membership in A.
        String revokePath = pathA + "/" + membershipA.getId();

        mockMvc.perform(delete(revokePath).servletPath(revokePath).with(adminJwt())).andExpect(status().isNoContent());

        assertThat(membershipRepository.findById(membershipA.getId()).orElseThrow().isActive()).isFalse();

        // 8. Existing JWT must no longer grant business access.
        mockMvc
            .perform(get("/api/competitors").servletPath("/api/competitors").with(userJwt(user.getId())))
            .andExpect(status().isForbidden());

        // 9. After revocation, ADMIN can assign user to B.
        mockMvc
            .perform(post(pathB).servletPath(pathB).contentType(MediaType.APPLICATION_JSON).content(body).with(adminJwt()))
            .andExpect(status().isCreated());

        TenantMembership membershipB = membershipRepository.findOneByTenant_IdAndUser_Id(tenantB.getId(), user.getId()).orElseThrow();

        membershipIds.add(membershipB.getId());

        assertThat(membershipB.isActive()).isTrue();

        // 10. Business access works again under organization B.
        mockMvc.perform(get("/api/competitors").servletPath("/api/competitors").with(userJwt(user.getId()))).andExpect(status().isOk());
    }

    private RequestPostProcessor adminJwt() {
        return jwt()
            .jwt(token -> token.claim(SecurityUtils.USER_ID_CLAIM, 1L))
            .authorities(new SimpleGrantedAuthority(AuthoritiesConstants.ADMIN));
    }

    private RequestPostProcessor userJwt(Long userId) {
        return jwt()
            .jwt(token -> token.claim(SecurityUtils.USER_ID_CLAIM, userId))
            .authorities(new SimpleGrantedAuthority(AuthoritiesConstants.USER));
    }

    private User createUser() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        User user = new User();
        user.setLogin("memberapi" + suffix);
        user.setPassword("x".repeat(60));
        user.setEmail("memberapi" + suffix + "@example.invalid");
        user.setActivated(true);
        user.setLangKey("en");

        user.setAuthorities(Set.of(authorityRepository.findById(AuthoritiesConstants.USER).orElseThrow()));

        user = userRepository.saveAndFlush(user);
        userIds.add(user.getId());

        return user;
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
