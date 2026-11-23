package com.mycompany.myapp.repository;

import com.mycompany.myapp.domain.TenantMembership;
import com.mycompany.myapp.domain.enumeration.TenantStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface TenantMembershipRepository extends JpaRepository<TenantMembership, UUID> {
    boolean existsByTenant_IdAndUser_IdAndActiveTrue(UUID tenantId, Long userId);

    @Query(
        """
        SELECT membership
        FROM TenantMembership membership
        JOIN FETCH membership.tenant tenant
        WHERE membership.user.id = :userId
          AND membership.active = true
          AND tenant.status = :status
        """
    )
    Optional<TenantMembership> findActiveMembershipByUserId(@Param("userId") Long userId, @Param("status") TenantStatus status);

    @Query(
        """
        SELECT membership
        FROM TenantMembership membership
        JOIN FETCH membership.tenant tenant
        WHERE membership.user.id = :userId
          AND membership.active = true
          AND tenant.status = :status
        ORDER BY tenant.name
        """
    )
    List<TenantMembership> findActiveMembershipsByUserId(@Param("userId") Long userId, @Param("status") TenantStatus status);

    Optional<TenantMembership> findOneByUser_IdAndActiveTrue(Long userId);

    Optional<TenantMembership> findOneByTenant_IdAndUser_Id(UUID tenantId, Long userId);

    @Query(
        """
        SELECT membership
        FROM TenantMembership membership
        JOIN FETCH membership.user
        WHERE membership.tenant.id = :tenantId
        ORDER BY membership.createdAt
        """
    )
    List<TenantMembership> findAllByTenantIdWithUser(@Param("tenantId") UUID tenantId);
}
