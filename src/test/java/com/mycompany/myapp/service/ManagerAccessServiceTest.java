package com.mycompany.myapp.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.mycompany.myapp.config.ApplicationProperties;
import com.mycompany.myapp.domain.enumeration.ManagerPermissionType;
import com.mycompany.myapp.domain.enumeration.TenantStatus;
import com.mycompany.myapp.multitenancy.TenantContext;
import com.mycompany.myapp.repository.ManagerAssignmentRepository;
import com.mycompany.myapp.repository.TenantMembershipRepository;
import com.mycompany.myapp.repository.TenantRepository;
import com.mycompany.myapp.security.AuthoritiesConstants;
import com.mycompany.myapp.security.SecurityUtils;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.web.server.ResponseStatusException;

class ManagerAccessServiceTest {

    private static final Long CURRENT_USER = 10L;
    private static final Long CLIENT = 20L;

    private UUID tenantId;

    private ManagerAssignmentRepository assignments;
    private TenantMembershipRepository memberships;
    private TenantRepository tenants;
    private ManagerAccessService service;

    @BeforeEach
    void setup() {
        tenantId = UUID.randomUUID();
        TenantContext.setTenantId(tenantId);

        assignments = mock(ManagerAssignmentRepository.class);
        memberships = mock(TenantMembershipRepository.class);
        tenants = mock(TenantRepository.class);

        ApplicationProperties properties = new ApplicationProperties();
        properties.getMultitenancy().setEnabled(true);

        service = new ManagerAccessService(assignments, memberships, tenants, properties);

        when(tenants.existsByIdAndStatus(tenantId, TenantStatus.ACTIVE)).thenReturn(true);
    }

    @AfterEach
    void cleanup() {
        TenantContext.clear();
    }

    @Test
    void userCanViewOwnDataButNotAnotherUsersData() {
        member(CURRENT_USER);
        member(CLIENT);

        try (var security = authenticate(AuthoritiesConstants.USER)) {
            assertThat(service.canView(CURRENT_USER)).isTrue();
            assertThat(service.canView(CLIENT)).isFalse();

            assertThat(service.hasPermission(CLIENT, ManagerPermissionType.COMPETITORS_EDIT)).isFalse();
        }

        verifyNoInteractions(assignments);
    }

    @Test
    void managerRequiresSpecificPermission() {
        member(CURRENT_USER);
        member(CLIENT);

        when(assignments.hasPermissionInTenant(tenantId, CURRENT_USER, CLIENT, ManagerPermissionType.VIEW)).thenReturn(true);

        try (var security = authenticate(AuthoritiesConstants.MANAGER)) {
            assertThat(service.canView(CLIENT)).isTrue();

            assertThat(service.hasPermission(CLIENT, ManagerPermissionType.VIEW)).isTrue();

            assertThat(service.hasPermission(CLIENT, ManagerPermissionType.COMPETITORS_EDIT)).isFalse();
        }
    }

    @Test
    void managerCannotAccessClientOutsideTenant() {
        member(CURRENT_USER);
        // CLIENT is not a member of this tenant.

        try (var security = authenticate(AuthoritiesConstants.MANAGER)) {
            assertThat(service.canView(CLIENT)).isFalse();

            assertThat(service.hasPermission(CLIENT, ManagerPermissionType.VIEW)).isFalse();
        }

        verifyNoInteractions(assignments);
    }

    @Test
    void globalAdminDoesNotNeedTenantMembership() {
        member(CLIENT);
        // ADMIN has no TenantMembership.

        try (var security = authenticate(AuthoritiesConstants.ADMIN)) {
            assertThat(service.canView(CLIENT)).isTrue();

            assertThat(service.hasPermission(CLIENT, ManagerPermissionType.COMPETITORS_EDIT)).isTrue();
        }

        verify(memberships, never()).existsByTenant_IdAndUser_IdAndActiveTrue(tenantId, CURRENT_USER);
    }

    @Test
    void userWithoutMembershipIsRejected() {
        try (var security = authenticate(AuthoritiesConstants.USER)) {
            assertThatThrownBy(() -> service.canView(CURRENT_USER)).isInstanceOf(ResponseStatusException.class);
        }
    }

    @Test
    void managerViewableClientsExcludeOtherTenants() {
        member(CURRENT_USER);
        member(CLIENT);

        when(assignments.findClientUserIdsInTenant(tenantId, CURRENT_USER, ManagerPermissionType.VIEW)).thenReturn(List.of(CLIENT, 30L));

        try (var security = authenticate(AuthoritiesConstants.MANAGER)) {
            assertThat(service.getViewableClientUserIds()).containsExactly(CLIENT);
        }
    }

    private void member(Long userId) {
        when(memberships.existsByTenant_IdAndUser_IdAndActiveTrue(tenantId, userId)).thenReturn(true);
    }

    private MockedStatic<SecurityUtils> authenticate(String authority) {
        MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class);

        security.when(SecurityUtils::getCurrentUserId).thenReturn(Optional.of(CURRENT_USER));

        security.when(() -> SecurityUtils.hasCurrentUserThisAuthority(authority)).thenReturn(true);

        return security;
    }
}
