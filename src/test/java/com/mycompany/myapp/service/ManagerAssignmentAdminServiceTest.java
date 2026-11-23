package com.mycompany.myapp.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.mycompany.myapp.config.ApplicationProperties;
import com.mycompany.myapp.domain.ManagerAssignment;
import com.mycompany.myapp.repository.ManagerAssignmentRepository;
import com.mycompany.myapp.repository.TenantMembershipRepository;
import com.mycompany.myapp.repository.TenantRepository;
import com.mycompany.myapp.repository.UserRepository;
import com.mycompany.myapp.security.AuthoritiesConstants;
import com.mycompany.myapp.security.SecurityUtils;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

class ManagerAssignmentAdminServiceTest {

    private ManagerAssignmentRepository repository;
    private ManagerAssignmentAdminService service;

    @BeforeEach
    void setup() {
        repository = mock(ManagerAssignmentRepository.class);

        ApplicationProperties properties = new ApplicationProperties();
        properties.getMultitenancy().setEnabled(true);

        service = new ManagerAssignmentAdminService(
            repository,
            mock(UserRepository.class),
            mock(TenantRepository.class),
            mock(TenantMembershipRepository.class),
            properties
        );
    }

    @Test
    void globalAdminCanListAllAssignmentsWithoutTenant() {
        when(repository.findAllWithRelationships()).thenReturn(List.of(new ManagerAssignment()));

        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(() -> SecurityUtils.hasCurrentUserThisAuthority(AuthoritiesConstants.ADMIN)).thenReturn(true);

            assertThat(service.findAll()).hasSize(1);
        }

        verify(repository).findAllWithRelationships();
        verify(repository, never()).findAllWithRelationshipsInTenant(any());
    }

    @Test
    void globalAdminCanFindAssignmentWithoutTenant() {
        when(repository.findOneWithRelationships(12L)).thenReturn(Optional.of(new ManagerAssignment()));

        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(() -> SecurityUtils.hasCurrentUserThisAuthority(AuthoritiesConstants.ADMIN)).thenReturn(true);

            assertThat(service.findOne(12L)).isNotNull();
        }

        verify(repository).findOneWithRelationships(12L);
        verify(repository, never()).findOneWithRelationshipsInTenant(anyLong(), any());
    }
}
