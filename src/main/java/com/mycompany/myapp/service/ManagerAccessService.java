package com.mycompany.myapp.service;

import com.mycompany.myapp.config.ApplicationProperties;
import com.mycompany.myapp.domain.enumeration.ManagerPermissionType;
import com.mycompany.myapp.domain.enumeration.TenantStatus;
import com.mycompany.myapp.multitenancy.TenantContext;
import com.mycompany.myapp.repository.ManagerAssignmentRepository;
import com.mycompany.myapp.repository.TenantMembershipRepository;
import com.mycompany.myapp.repository.TenantRepository;
import com.mycompany.myapp.security.AuthoritiesConstants;
import com.mycompany.myapp.security.SecurityUtils;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true)
public class ManagerAccessService {

    private final ManagerAssignmentRepository managerAssignmentRepository;
    private final TenantMembershipRepository tenantMembershipRepository;
    private final TenantRepository tenantRepository;
    private final ApplicationProperties applicationProperties;

    public ManagerAccessService(
        ManagerAssignmentRepository managerAssignmentRepository,
        TenantMembershipRepository tenantMembershipRepository,
        TenantRepository tenantRepository,
        ApplicationProperties applicationProperties
    ) {
        this.managerAssignmentRepository = managerAssignmentRepository;
        this.tenantMembershipRepository = tenantMembershipRepository;
        this.tenantRepository = tenantRepository;
        this.applicationProperties = applicationProperties;
    }

    /**
     * Может ли текущий пользователь вообще видеть
     * бизнес-данные указанного клиента.
     */
    public boolean canView(Long clientUserId) {
        Long currentUserId = requireCurrentUserId();

        if (applicationProperties.getMultitenancy().isEnabled()) {
            UUID tenantId = requireTenantId(currentUserId);

            if (!isActiveTenantMember(tenantId, clientUserId)) {
                return false;
            }

            if (isAdmin() || currentUserId.equals(clientUserId)) {
                return true;
            }

            if (!isManager()) {
                return false;
            }

            return managerAssignmentRepository.hasPermissionInTenant(tenantId, currentUserId, clientUserId, ManagerPermissionType.VIEW);
        }

        if (isAdmin()) {
            return true;
        }

        if (currentUserId.equals(clientUserId)) {
            return true;
        }

        if (!isManager()) {
            return false;
        }

        return managerAssignmentRepository.hasPermission(currentUserId, clientUserId, ManagerPermissionType.VIEW);
    }

    public boolean hasPermission(Long clientUserId, ManagerPermissionType permission) {
        Long currentUserId = requireCurrentUserId();

        if (applicationProperties.getMultitenancy().isEnabled()) {
            UUID tenantId = requireTenantId(currentUserId);

            if (!isActiveTenantMember(tenantId, clientUserId)) {
                return false;
            }

            if (isAdmin() || currentUserId.equals(clientUserId)) {
                return true;
            }

            if (!isManager()) {
                return false;
            }

            boolean canView = managerAssignmentRepository.hasPermissionInTenant(
                tenantId,
                currentUserId,
                clientUserId,
                ManagerPermissionType.VIEW
            );

            if (!canView) {
                return false;
            }

            if (permission == ManagerPermissionType.VIEW) {
                return true;
            }

            return managerAssignmentRepository.hasPermissionInTenant(tenantId, currentUserId, clientUserId, permission);
        }

        if (isAdmin()) {
            return true;
        }

        if (currentUserId.equals(clientUserId)) {
            return true;
        }

        if (!isManager()) {
            return false;
        }

        boolean canView = managerAssignmentRepository.hasPermission(currentUserId, clientUserId, ManagerPermissionType.VIEW);

        if (!canView) {
            return false;
        }

        if (permission == ManagerPermissionType.VIEW) {
            return true;
        }

        return managerAssignmentRepository.hasPermission(currentUserId, clientUserId, permission);
    }

    public boolean isAssignedTo(Long clientUserId) {
        Long currentUserId = requireCurrentUserId();

        if (applicationProperties.getMultitenancy().isEnabled()) {
            UUID tenantId = requireTenantId(currentUserId);

            if (!isActiveTenantMember(tenantId, clientUserId)) {
                return false;
            }

            if (!isManager()) {
                return false;
            }

            return managerAssignmentRepository.existsActiveAssignmentInTenant(tenantId, currentUserId, clientUserId);
        }

        if (!isManager()) {
            return false;
        }

        return managerAssignmentRepository.existsByManagerIdAndClientUserIdAndActiveTrue(currentUserId, clientUserId);
    }

    public List<Long> getViewableClientUserIds() {
        Long currentUserId = requireCurrentUserId();

        if (isAdmin()) {
            throw new IllegalStateException("Global admin scope must not be converted to client ids");
        }

        Set<Long> ownerIds = new LinkedHashSet<>();

        if (applicationProperties.getMultitenancy().isEnabled()) {
            UUID tenantId = requireTenantId(currentUserId);

            if (SecurityUtils.hasCurrentUserThisAuthority(AuthoritiesConstants.USER)) {
                ownerIds.add(currentUserId);
            }

            if (isManager()) {
                List<Long> clientIds = managerAssignmentRepository.findClientUserIdsInTenant(
                    tenantId,
                    currentUserId,
                    ManagerPermissionType.VIEW
                );

                for (Long clientId : clientIds) {
                    if (isActiveTenantMember(tenantId, clientId)) {
                        ownerIds.add(clientId);
                    }
                }
            }

            return List.copyOf(ownerIds);
        }

        if (SecurityUtils.hasCurrentUserThisAuthority(AuthoritiesConstants.USER)) {
            ownerIds.add(currentUserId);
        }

        if (isManager()) {
            ownerIds.addAll(
                managerAssignmentRepository.findClientUserIdsByManagerIdAndPermission(currentUserId, ManagerPermissionType.VIEW)
            );
        }

        return List.copyOf(ownerIds);
    }

    private UUID requireTenantId(Long currentUserId) {
        if (!TenantContext.hasTenant()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tenant context is required");
        }

        UUID tenantId;

        try {
            tenantId = UUID.fromString(TenantContext.getTenantIdentifier());
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Invalid tenant context");
        }

        if (!tenantRepository.existsByIdAndStatus(tenantId, TenantStatus.ACTIVE)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Organization is not active");
        }

        if (!isAdmin() && !isActiveTenantMember(tenantId, currentUserId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "User does not belong to the selected organization");
        }

        return tenantId;
    }

    private boolean isActiveTenantMember(UUID tenantId, Long userId) {
        return tenantMembershipRepository.existsByTenant_IdAndUser_IdAndActiveTrue(tenantId, userId);
    }

    private Long requireCurrentUserId() {
        return SecurityUtils.getCurrentUserId().orElseThrow(() ->
            new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Current user id not found")
        );
    }

    private boolean isAdmin() {
        return SecurityUtils.hasCurrentUserThisAuthority(AuthoritiesConstants.ADMIN);
    }

    private boolean isManager() {
        return SecurityUtils.hasCurrentUserThisAuthority(AuthoritiesConstants.MANAGER);
    }
}
