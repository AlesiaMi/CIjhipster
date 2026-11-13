package com.mycompany.myapp.repository;

import com.mycompany.myapp.domain.Tenant;
import com.mycompany.myapp.domain.enumeration.TenantStatus;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface TenantRepository extends JpaRepository<Tenant, UUID> {
    boolean existsByIdAndStatus(UUID id, TenantStatus status);

    boolean existsBySchemaName(String schemaName);
}
