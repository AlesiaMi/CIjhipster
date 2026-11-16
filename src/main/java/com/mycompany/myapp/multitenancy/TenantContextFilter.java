package com.mycompany.myapp.multitenancy;

import com.mycompany.myapp.domain.TenantMembership;
import com.mycompany.myapp.domain.enumeration.TenantStatus;
import com.mycompany.myapp.repository.TenantMembershipRepository;
import com.mycompany.myapp.security.SecurityUtils;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

public class TenantContextFilter extends OncePerRequestFilter {

    private final TenantMembershipRepository tenantMembershipRepository;

    private final boolean enabled;

    public TenantContextFilter(TenantMembershipRepository tenantMembershipRepository, boolean enabled) {
        this.tenantMembershipRepository = tenantMembershipRepository;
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
            path.startsWith("/api/analysis-test/") ||
            path.equals("/api/import/progress/ws") ||
            path.startsWith("/api/account/") ||
            (HttpMethod.POST.matches(request.getMethod()) && path.equals("/api/tenants"))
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

            // Получаем ID пользователя из JWT.
            Optional<Long> userIdOptional = SecurityUtils.getCurrentUserId();

            if (userIdOptional.isEmpty()) {
                response.sendError(HttpServletResponse.SC_FORBIDDEN, "Authenticated user ID was not found");
                return;
            }

            Long userId = userIdOptional.get();

            // Ищем единственное активное членство пользователя.
            Optional<TenantMembership> membershipOptional = tenantMembershipRepository.findActiveMembershipByUserId(
                userId,
                TenantStatus.ACTIVE
            );

            if (membershipOptional.isEmpty()) {
                response.sendError(HttpServletResponse.SC_FORBIDDEN, "User does not belong to an active organization");
                return;
            }

            TenantMembership membership = membershipOptional.get();

            // Устанавливаем организацию для текущего запроса.
            TenantContext.setTenantId(membership.getTenant().getId());

            filterChain.doFilter(request, response);
        } finally {
            // Обязательно очищаем контекст после каждого запроса.
            TenantContext.clear();
        }
    }
}
