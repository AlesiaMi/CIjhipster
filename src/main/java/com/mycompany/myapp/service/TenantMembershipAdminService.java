package com.mycompany.myapp.service;

import com.mycompany.myapp.domain.Tenant;
import com.mycompany.myapp.domain.TenantMembership;
import com.mycompany.myapp.domain.User;
import com.mycompany.myapp.domain.enumeration.TenantRole;
import com.mycompany.myapp.domain.enumeration.TenantStatus;
import com.mycompany.myapp.repository.ManagerAssignmentRepository;
import com.mycompany.myapp.repository.TenantMembershipRepository;
import com.mycompany.myapp.repository.TenantRepository;
import com.mycompany.myapp.repository.UserRepository;
import com.mycompany.myapp.security.AuthoritiesConstants;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class TenantMembershipAdminService {

    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final TenantMembershipRepository membershipRepository;
    private final ManagerAssignmentRepository assignmentRepository;

    public TenantMembershipAdminService(
        TenantRepository tenantRepository,
        UserRepository userRepository,
        TenantMembershipRepository membershipRepository,
        ManagerAssignmentRepository assignmentRepository
    ) {
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
        this.membershipRepository = membershipRepository;
        this.assignmentRepository = assignmentRepository;
    }

    @Transactional(readOnly = true)
    public List<MemberResponse> findAll(UUID tenantId) {
        requireTenant(tenantId);

        return membershipRepository.findAllByTenantIdWithUser(tenantId).stream().map(this::toResponse).toList();
    }

    public MemberResponse add(UUID tenantId, AddMemberRequest request) {
        Tenant tenant = requireTenant(tenantId);

        if (tenant.getStatus() != TenantStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Organization is not active");
        }

        User user = userRepository
            .findByIdForMembershipUpdate(request.userId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        validateRole(user, request.role());

        // Only one active organization per USER/MANAGER.
        if (membershipRepository.findOneByUser_IdAndActiveTrue(user.getId()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "User already has an active organization");
        }

        // Reuse a previously deactivated membership
        // to avoid a duplicate tenant/user pair.
        TenantMembership membership = membershipRepository
            .findOneByTenant_IdAndUser_Id(tenantId, user.getId())
            .orElseGet(() -> new TenantMembership(tenant, user, request.role()));

        membership.setRole(request.role());
        membership.setActive(true);

        membership = membershipRepository.saveAndFlush(membership);

        return toResponse(membership);
    }

    public void revoke(UUID tenantId, UUID membershipId) {
        requireTenant(tenantId);

        TenantMembership membership = membershipRepository
            .findById(membershipId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Membership not found"));

        if (!tenantId.equals(membership.getTenant().getId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Membership not found");
        }

        if (!membership.isActive()) {
            return;
        }

        Long userId = membership.getUser().getId();

        // Do not resurrect old manager permissions
        // if the user joins the organization again.
        assignmentRepository.deactivateAssignmentsForTenantUser(tenantId, userId);

        membership.setActive(false);
        membershipRepository.saveAndFlush(membership);
    }

    private Tenant requireTenant(UUID tenantId) {
        return tenantRepository
            .findById(tenantId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found"));
    }

    private void validateRole(User user, TenantRole role) {
        if (role != TenantRole.MANAGER && role != TenantRole.MEMBER) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only MANAGER or MEMBER role is supported");
        }

        boolean globalAdmin = hasAuthority(user, AuthoritiesConstants.ADMIN);

        if (globalAdmin) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Global ADMIN cannot be assigned to a tenant");
        }

        String requiredAuthority = role == TenantRole.MANAGER ? AuthoritiesConstants.MANAGER : AuthoritiesConstants.USER;

        if (!hasAuthority(user, requiredAuthority)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "User does not have the required system authority");
        }
    }

    private boolean hasAuthority(User user, String authority) {
        return user
            .getAuthorities()
            .stream()
            .anyMatch(a -> authority.equals(a.getName()));
    }

    private MemberResponse toResponse(TenantMembership membership) {
        return new MemberResponse(
            membership.getId(),
            membership.getUser().getId(),
            membership.getUser().getLogin(),
            membership.getRole(),
            membership.isActive()
        );
    }

    public record AddMemberRequest(@NotNull Long userId, @NotNull TenantRole role) {}

    public record MemberResponse(UUID id, Long userId, String login, TenantRole role, boolean active) {}
}
