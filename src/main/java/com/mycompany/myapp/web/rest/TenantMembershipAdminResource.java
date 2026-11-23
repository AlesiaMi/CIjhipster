package com.mycompany.myapp.web.rest;

import com.mycompany.myapp.security.AuthoritiesConstants;
import com.mycompany.myapp.service.TenantMembershipAdminService;
import com.mycompany.myapp.service.TenantMembershipAdminService.AddMemberRequest;
import com.mycompany.myapp.service.TenantMembershipAdminService.MemberResponse;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/tenants/{tenantId}/memberships")
@PreAuthorize("hasAuthority('" + AuthoritiesConstants.ADMIN + "')")
public class TenantMembershipAdminResource {

    private final TenantMembershipAdminService service;

    public TenantMembershipAdminResource(TenantMembershipAdminService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<List<MemberResponse>> getAll(@PathVariable UUID tenantId) {
        return ResponseEntity.ok(service.findAll(tenantId));
    }

    @PostMapping
    public ResponseEntity<MemberResponse> add(@PathVariable UUID tenantId, @Valid @RequestBody AddMemberRequest request) {
        MemberResponse member = service.add(tenantId, request);

        URI location = URI.create("/api/admin/tenants/" + tenantId + "/memberships/" + member.id());

        return ResponseEntity.created(location).body(member);
    }

    @DeleteMapping("/{membershipId}")
    public ResponseEntity<Void> revoke(@PathVariable UUID tenantId, @PathVariable UUID membershipId) {
        service.revoke(tenantId, membershipId);

        return ResponseEntity.noContent().build();
    }
}
