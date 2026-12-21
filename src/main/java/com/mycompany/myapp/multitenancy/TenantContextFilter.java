package com.mycompany.myapp.multitenancy;

import com.mycompany.myapp.domain.TenantMembership;
import com.mycompany.myapp.domain.enumeration.TenantStatus;
import com.mycompany.myapp.repository.TenantMembershipRepository;
import com.mycompany.myapp.repository.TenantRepository;
import com.mycompany.myapp.security.AuthoritiesConstants;
import com.mycompany.myapp.security.SecurityUtils;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

public class TenantContextFilter extends OncePerRequestFilter {

    private final TenantMembershipRepository tenantMembershipRepository;
    private final TenantRepository tenantRepository;
    private final boolean enabled;

    public TenantContextFilter(TenantMembershipRepository tenantMembershipRepository, TenantRepository tenantRepository, boolean enabled) {
        this.tenantMembershipRepository = tenantMembershipRepository;
        this.tenantRepository = tenantRepository;
        this.enabled = enabled;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!enabled) {
            return true;
        }

        String path = request.getServletPath();

        return (
            path.equals("/api/authenticate") ||
            path.equals("/api/register") ||
            path.equals("/api/activate") ||
            path.startsWith("/api/account/reset-password/") ||
            path.equals("/api/import/progress/ws") ||
            path.equals("/api/account") ||
            path.startsWith("/api/account/")
        );
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
        throws ServletException, IOException {
        // Убираем возможный контекст, оставшийся в потоке.
        TenantContext.clear();

        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

            // Публичные запросы без аутентификации пропускаем.
            if (authentication == null || !authentication.isAuthenticated() || authentication instanceof AnonymousAuthenticationToken) {
                filterChain.doFilter(request, response);
                return;
            }

            // Global organization management does not require tenant membership.
            String path = request.getServletPath();

            boolean globalTenantManagement = path.equals("/api/admin/tenants") || path.startsWith("/api/admin/tenants/");

            boolean isGlobalAdmin = authentication
                .getAuthorities()
                .stream()
                .anyMatch(authority -> AuthoritiesConstants.ADMIN.equals(authority.getAuthority()));

            boolean globalManagerAssignmentsRead =
                "GET".equals(request.getMethod()) &&
                (path.equals("/api/admin/manager-assignments") || path.startsWith("/api/admin/manager-assignments/"));

            boolean globalAdminApi =
                globalTenantManagement ||
                globalManagerAssignmentsRead ||
                path.equals("/api/admin/application-settings") ||
                path.equals("/api/admin/ci-dashboard/aggregate") ||
                path.equals("/api/admin/users") ||
                path.startsWith("/api/admin/users/") ||
                path.equals("/api/authorities") ||
                path.startsWith("/api/authorities/");
            if (isGlobalAdmin && globalAdminApi) {
                // Global operations use public tables.
                filterChain.doFilter(request, response);
                return;
            }

            if (isGlobalAdmin) {
                // Tenant business operations require explicit selection.
                String tenantHeader = request.getHeader("X-Tenant-Id");

                if (tenantHeader == null || tenantHeader.isBlank()) {
                    response.sendError(HttpServletResponse.SC_FORBIDDEN, "X-Tenant-Id is required for tenant operations");
                    return;
                }

                UUID tenantId;

                try {
                    tenantId = UUID.fromString(tenantHeader);
                } catch (IllegalArgumentException exception) {
                    response.sendError(HttpServletResponse.SC_BAD_REQUEST, "Invalid X-Tenant-Id");
                    return;
                }

                if (!tenantRepository.existsByIdAndStatus(tenantId, TenantStatus.ACTIVE)) {
                    response.sendError(HttpServletResponse.SC_FORBIDDEN, "Organization is not active");
                    return;
                }

                TenantContext.setTenantId(tenantId);
                filterChain.doFilter(request, response);
                return;
            }

            // Получаем ID пользователя из JWT.
            Optional<Long> userIdOptional = SecurityUtils.getCurrentUserId();
            if (userIdOptional.isEmpty()) {
                response.sendError(HttpServletResponse.SC_FORBIDDEN, "Authenticated user ID was not found");
                return;
            }

            Long userId = userIdOptional.orElseThrow();

            // Ищем единственное активное членство пользователя.
            Optional<TenantMembership> membershipOptional = tenantMembershipRepository.findActiveMembershipByUserId(
                userId,
                TenantStatus.ACTIVE
            );

            if (membershipOptional.isEmpty()) {
                response.sendError(HttpServletResponse.SC_FORBIDDEN, "User does not belong to an active organization");
                return;
            }

            TenantMembership membership = membershipOptional.orElseThrow();

            // Устанавливаем организацию для текущего запроса.
            TenantContext.setTenantId(membership.getTenant().getId());

            filterChain.doFilter(request, response);
        } finally {
            // Обязательно очищаем контекст после каждого запроса.
            TenantContext.clear();
        }
    }
}
