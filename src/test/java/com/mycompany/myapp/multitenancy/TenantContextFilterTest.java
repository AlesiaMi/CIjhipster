package com.mycompany.myapp.multitenancy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.mycompany.myapp.domain.enumeration.TenantStatus;
import com.mycompany.myapp.repository.TenantMembershipRepository;
import com.mycompany.myapp.security.SecurityUtils;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

class TenantContextFilterTest {

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        TenantContext.clear();
    }

    @Test
    void disabledFilterDoesNotRequireTenantMembership() throws Exception {
        TenantMembershipRepository repository = mock(TenantMembershipRepository.class);
        TenantContextFilter filter = new TenantContextFilter(repository, false);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/news-items");
        request.setServletPath("/api/news-items");

        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainReached = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> chainReached.set(true));

        assertThat(chainReached.get()).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
        verifyNoInteractions(repository);
    }

    @Test
    void enabledFilterRejectsUserWithoutActiveMembership() throws Exception {
        TenantMembershipRepository repository = mock(TenantMembershipRepository.class);
        TenantContextFilter filter = new TenantContextFilter(repository, true);

        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken("user", "test", List.of(new SimpleGrantedAuthority("ROLE_USER")))
        );

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/news-items");
        request.setServletPath("/api/news-items");

        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainReached = new AtomicBoolean(false);

        try (MockedStatic<SecurityUtils> securityUtils = mockStatic(SecurityUtils.class)) {
            securityUtils.when(SecurityUtils::getCurrentUserId).thenReturn(Optional.of(42L));

            when(repository.findActiveMembershipByUserId(42L, TenantStatus.ACTIVE)).thenReturn(Optional.empty());

            filter.doFilter(request, response, (req, res) -> chainReached.set(true));
        }

        assertThat(chainReached.get()).isFalse();
        assertThat(response.getStatus()).isEqualTo(403);
        verify(repository).findActiveMembershipByUserId(42L, TenantStatus.ACTIVE);
    }
}
