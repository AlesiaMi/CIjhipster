package com.mycompany.myapp.web.rest;

import com.mycompany.myapp.domain.Tenant;
import com.mycompany.myapp.domain.enumeration.TenantStatus;
import com.mycompany.myapp.repository.TenantRepository;
import com.mycompany.myapp.security.AuthoritiesConstants;
import com.mycompany.myapp.service.TenantProvisioningService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/tenants")
@PreAuthorize("hasAuthority('" + AuthoritiesConstants.ADMIN + "')")
public class TenantResource {

    private final TenantProvisioningService provisioningService;
    private final TenantRepository tenantRepository;

    public TenantResource(TenantProvisioningService provisioningService, TenantRepository tenantRepository) {
        this.provisioningService = provisioningService;
        this.tenantRepository = tenantRepository;
    }

    @PostMapping
    public ResponseEntity<TenantResponse> create(@Valid @RequestBody CreateTenantRequest request) {
        Tenant tenant = provisioningService.createTenant(request.name());

        return ResponseEntity.created(URI.create("/api/admin/tenants/" + tenant.getId())).body(TenantResponse.from(tenant));
    }

    @GetMapping
    public List<TenantResponse> getAll() {
        return tenantRepository.findAll().stream().map(TenantResponse::from).toList();
    }

    @GetMapping("/{id}")
    public TenantResponse getOne(@PathVariable UUID id) {
        Tenant tenant = tenantRepository
            .findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found"));

        return TenantResponse.from(tenant);
    }

    @PostMapping("/{id}/retry")
    public TenantResponse retry(@PathVariable UUID id) {
        Tenant tenant = provisioningService.retryTenant(id);
        return TenantResponse.from(tenant);
    }

    public record CreateTenantRequest(@NotBlank @Size(max = 150) String name) {}

    public record TenantResponse(UUID id, String name, String schemaName, TenantStatus status, Instant createdAt, String failureReason) {
        public static TenantResponse from(Tenant tenant) {
            return new TenantResponse(
                tenant.getId(),
                tenant.getName(),
                tenant.getSchemaName(),
                tenant.getStatus(),
                tenant.getCreatedAt(),
                tenant.getFailureReason()
            );
        }
    }
}
