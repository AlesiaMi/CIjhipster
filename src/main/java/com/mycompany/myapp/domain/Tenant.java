package com.mycompany.myapp.domain;

import com.mycompany.myapp.domain.enumeration.TenantStatus;
import com.mycompany.myapp.multitenancy.TenantSchemaNames;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

@Entity
@Table(name = "tenant", schema = "public")
public class Tenant implements Serializable, Persistable<UUID> {

    @Serial
    private static final long serialVersionUID = 1L;

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "schema_name", nullable = false, unique = true, length = 63, updatable = false)
    private String schemaName;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TenantStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "failure_reason", length = 1000)
    private String failureReason;

    @Transient
    private boolean newEntity = true;

    protected Tenant() {}

    public Tenant(String name) {
        this.id = UUID.randomUUID();
        this.name = name == null ? null : name.trim();
        this.schemaName = TenantSchemaNames.forTenant(this.id);
        this.status = TenantStatus.PROVISIONING;
        this.createdAt = Instant.now();
    }

    @PrePersist
    public void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }

        if (schemaName == null) {
            schemaName = TenantSchemaNames.forTenant(id);
        }

        if (createdAt == null) {
            createdAt = Instant.now();
        }

        if (status == null) {
            status = TenantStatus.PROVISIONING;
        }
    }

    @PostLoad
    @PostPersist
    public void markNotNew() {
        newEntity = false;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return newEntity;
    }

    public String getName() {
        return name;
    }

    public String getSchemaName() {
        return schemaName;
    }

    public TenantStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void markProvisioning() {
        this.status = TenantStatus.PROVISIONING;
        this.failureReason = null;
    }

    public void markActive() {
        this.status = TenantStatus.ACTIVE;
        this.failureReason = null;
    }

    public void markFailed(String reason) {
        this.status = TenantStatus.FAILED;

        if (reason == null) {
            this.failureReason = "Unknown provisioning error";
        } else {
            this.failureReason = reason.substring(0, Math.min(reason.length(), 1000));
        }
    }

    public void suspend() {
        this.status = TenantStatus.SUSPENDED;
    }
}
