package com.mycompany.myapp.multitenancy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.mycompany.myapp.domain.enumeration.TenantStatus;
import com.mycompany.myapp.repository.TenantMembershipRepository;
import com.mycompany.myapp.repository.TenantRepository;
import com.mycompany.myapp.repository.TenantRepository;
import com.mycompany.myapp.security.SecurityUtils;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

class TenantContextFilterTest {

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        TenantContext.clear();
    }

    @Test
    void disabledFilterDoesNotRequireTenantMembership() throws Exception {
        TenantMembershipRepository repository = mock(TenantMembershipRepository.class);
        TenantRepository tenantRepository = mock(TenantRepository.class);
        TenantContextFilter filter = new TenantContextFilter(repository, tenantRepository, false);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/news-items");
        request.setServletPath("/api/news-items");

        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainReached = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> chainReached.set(true));

        assertThat(chainReached.get()).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
        verifyNoInteractions(repository);
    }

    @Test
    void enabledFilterRejectsUserWithoutActiveMembership() throws Exception {
        TenantMembershipRepository repository = mock(TenantMembershipRepository.class);
        TenantRepository tenantRepository = mock(TenantRepository.class);
        TenantContextFilter filter = new TenantContextFilter(repository, tenantRepository, true);

        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken("user", "test", List.of(new SimpleGrantedAuthority("ROLE_USER")))
        );

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/news-items");
        request.setServletPath("/api/news-items");

        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainReached = new AtomicBoolean(false);

        try (MockedStatic<SecurityUtils> securityUtils = mockStatic(SecurityUtils.class)) {
            securityUtils.when(SecurityUtils::getCurrentUserId).thenReturn(Optional.of(42L));

            when(repository.findActiveMembershipByUserId(42L, TenantStatus.ACTIVE)).thenReturn(Optional.empty());

            filter.doFilter(request, response, (req, res) -> chainReached.set(true));
        }

        assertThat(chainReached.get()).isFalse();
        assertThat(response.getStatus()).isEqualTo(403);
        verify(repository).findActiveMembershipByUserId(42L, TenantStatus.ACTIVE);
    }

    @Test
    void globalAdminCanAccessAggregateWithoutTenant() throws Exception {
        TenantMembershipRepository memberships = mock(TenantMembershipRepository.class);
        TenantRepository tenants = mock(TenantRepository.class);

        TenantContextFilter filter = new TenantContextFilter(memberships, tenants, true);

        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken("admin", "test", List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
        );

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/admin/ci-dashboard/aggregate");
        request.setServletPath("/api/admin/ci-dashboard/aggregate");

        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean reached = new AtomicBoolean(false);

        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getCurrentUserId).thenReturn(Optional.of(1L));

            filter.doFilter(request, response, (req, res) -> {
                reached.set(true);
                assertThat(TenantContext.hasTenant()).isFalse();
            });
        }

        assertThat(reached.get()).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
        verifyNoInteractions(memberships, tenants);
    }

    @Test
    void globalAdminCannotAccessBusinessDataWithoutTenant() throws Exception {
        TenantMembershipRepository memberships = mock(TenantMembershipRepository.class);
        TenantRepository tenants = mock(TenantRepository.class);

        TenantContextFilter filter = new TenantContextFilter(memberships, tenants, true);

        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken("admin", "test", List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
        );

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/competitors");
        request.setServletPath("/api/competitors");

        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean reached = new AtomicBoolean(false);

        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getCurrentUserId).thenReturn(Optional.of(1L));

            filter.doFilter(request, response, (req, res) -> reached.set(true));
        }

        assertThat(reached.get()).isFalse();
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(TenantContext.hasTenant()).isFalse();
    }

    @Test
    void globalAdminCanSelectActiveTenant() throws Exception {
        TenantMembershipRepository memberships = mock(TenantMembershipRepository.class);
        TenantRepository tenants = mock(TenantRepository.class);

        TenantContextFilter filter = new TenantContextFilter(memberships, tenants, true);

        UUID tenantId = UUID.randomUUID();

        when(tenants.existsByIdAndStatus(tenantId, TenantStatus.ACTIVE)).thenReturn(true);

        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken("admin", "test", List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
        );

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/competitors");

        request.setServletPath("/api/competitors");
        request.addHeader("X-Tenant-Id", tenantId.toString());

        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> selectedTenant = new AtomicReference<>();

        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getCurrentUserId).thenReturn(Optional.of(1L));

            filter.doFilter(request, response, (req, res) -> selectedTenant.set(TenantContext.getTenantIdentifier()));
        }

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(selectedTenant.get()).isEqualTo(tenantId.toString());

        // Context must be cleared after the request.
        assertThat(TenantContext.hasTenant()).isFalse();

        verify(tenants).existsByIdAndStatus(tenantId, TenantStatus.ACTIVE);
        verifyNoInteractions(memberships);
    }

    @Test
    void globalAdminCanReadManagerAssignmentsWithoutTenant() throws Exception {
        TenantMembershipRepository memberships = mock(TenantMembershipRepository.class);
        TenantRepository tenants = mock(TenantRepository.class);
        TenantContextFilter filter = new TenantContextFilter(memberships, tenants, true);

        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken("admin", "test", List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
        );

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/admin/manager-assignments");
        request.setServletPath("/api/admin/manager-assignments");

        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean reached = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> {
            reached.set(true);
            assertThat(TenantContext.hasTenant()).isFalse();
        });

        assertThat(reached.get()).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
        verifyNoInteractions(memberships, tenants);
    }

    @Test
    void globalAdminCannotCreateManagerAssignmentWithoutTenant() throws Exception {
        TenantMembershipRepository memberships = mock(TenantMembershipRepository.class);
        TenantRepository tenants = mock(TenantRepository.class);
        TenantContextFilter filter = new TenantContextFilter(memberships, tenants, true);

        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken("admin", "test", List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
        );

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/admin/manager-assignments");
        request.setServletPath("/api/admin/manager-assignments");

        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean reached = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> reached.set(true));

        assertThat(reached.get()).isFalse();
        assertThat(response.getStatus()).isEqualTo(403);
        verifyNoInteractions(memberships, tenants);
    }
}
