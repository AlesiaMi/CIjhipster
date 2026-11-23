package com.mycompany.myapp.web.rest;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.mycompany.myapp.IntegrationTest;
import com.mycompany.myapp.security.AuthoritiesConstants;
import com.mycompany.myapp.security.SecurityUtils;
import com.mycompany.myapp.service.GeminiAnalysisService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
@AutoConfigureMockMvc
@TestPropertySource(properties = { "application.multitenancy.enabled=true", "spring.datasource.hikari.maximum-pool-size=5" })
class TenantSecurityIT {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private GeminiAnalysisService geminiAnalysisService;

    @Test
    void globalAdminCanListOrganizationsWithoutTenant() throws Exception {
        mockMvc
            .perform(
                get("/api/admin/tenants")
                    .servletPath("/api/admin/tenants")
                    .with(
                        jwt()
                            .jwt(token -> token.claim(SecurityUtils.USER_ID_CLAIM, 1L))
                            .authorities(new SimpleGrantedAuthority(AuthoritiesConstants.ADMIN))
                    )
            )
            .andExpect(status().isOk());
    }

    @Test
    void regularUserCannotAccessAdminOrganizations() throws Exception {
        mockMvc
            .perform(
                get("/api/admin/tenants")
                    .servletPath("/api/admin/tenants")
                    .with(
                        jwt()
                            .jwt(token -> token.claim(SecurityUtils.USER_ID_CLAIM, 999999L))
                            .authorities(new SimpleGrantedAuthority(AuthoritiesConstants.USER))
                    )
            )
            .andExpect(status().isForbidden());
    }

    @Test
    void adminMustSelectTenantForBusinessRequests() throws Exception {
        mockMvc
            .perform(
                get("/api/competitors")
                    .servletPath("/api/competitors")
                    .with(
                        jwt()
                            .jwt(token -> token.claim(SecurityUtils.USER_ID_CLAIM, 1L))
                            .authorities(new SimpleGrantedAuthority(AuthoritiesConstants.ADMIN))
                    )
            )
            .andExpect(status().isForbidden());

        mockMvc
            .perform(
                get("/api/competitors")
                    .servletPath("/api/competitors")
                    .header("X-Tenant-Id", "invalid-uuid")
                    .with(
                        jwt()
                            .jwt(token -> token.claim(SecurityUtils.USER_ID_CLAIM, 1L))
                            .authorities(new SimpleGrantedAuthority(AuthoritiesConstants.ADMIN))
                    )
            )
            .andExpect(status().isBadRequest());

        mockMvc
            .perform(
                get("/api/competitors")
                    .servletPath("/api/competitors")
                    .header("X-Tenant-Id", UUID.randomUUID().toString())
                    .with(
                        jwt()
                            .jwt(token -> token.claim(SecurityUtils.USER_ID_CLAIM, 1L))
                            .authorities(new SimpleGrantedAuthority(AuthoritiesConstants.ADMIN))
                    )
            )
            .andExpect(status().isForbidden());
    }

    @Test
    void userAndManagerWithoutMembershipCannotReadBusinessData() throws Exception {
        mockMvc
            .perform(
                get("/api/competitors")
                    .servletPath("/api/competitors")
                    .with(
                        jwt()
                            .jwt(token -> token.claim(SecurityUtils.USER_ID_CLAIM, 999999L))
                            .authorities(new SimpleGrantedAuthority(AuthoritiesConstants.USER))
                    )
            )
            .andExpect(status().isForbidden());

        mockMvc
            .perform(
                get("/api/competitors")
                    .servletPath("/api/competitors")
                    .with(
                        jwt()
                            .jwt(token -> token.claim(SecurityUtils.USER_ID_CLAIM, 999998L))
                            .authorities(new SimpleGrantedAuthority(AuthoritiesConstants.MANAGER))
                    )
            )
            .andExpect(status().isForbidden());
    }

    @Test
    void diagnosticEndpointRejectsAnonymousRequests() throws Exception {
        mockMvc.perform(get("/api/analysis-test/probe").servletPath("/api/analysis-test/probe")).andExpect(status().isUnauthorized());
    }

    @Test
    void diagnosticEndpointRequiresTenantForAdmin() throws Exception {
        mockMvc
            .perform(
                get("/api/analysis-test/probe")
                    .servletPath("/api/analysis-test/probe")
                    .with(
                        jwt()
                            .jwt(token -> token.claim(SecurityUtils.USER_ID_CLAIM, 1L))
                            .authorities(new SimpleGrantedAuthority(AuthoritiesConstants.ADMIN))
                    )
            )
            .andExpect(status().isForbidden());
    }
}
