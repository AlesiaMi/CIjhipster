package com.mycompany.myapp.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.mycompany.myapp.multitenancy.TenantContext;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

class TenantCacheVersionServiceTest {

    @AfterEach
    void cleanup() {
        TenantContext.clear();
    }

    @Test
    void separatesCacheKeysBetweenOrganizations() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);

        @SuppressWarnings("unchecked")
        ValueOperations<String, String> values = mock(ValueOperations.class);

        when(redis.opsForValue()).thenReturn(values);

        TenantCacheVersionService service = new TenantCacheVersionService(redis);

        UUID tenantA = UUID.randomUUID();
        UUID tenantB = UUID.randomUUID();

        TenantContext.setTenantId(tenantA);
        String keyA = service.namespace(42L);

        TenantContext.setTenantId(tenantB);
        String keyB = service.namespace(42L);

        assertThat(keyA).isNotEqualTo(keyB);

        assertThat(keyA).contains(tenantA.toString()).contains("owner:42");

        assertThat(keyB).contains(tenantB.toString()).contains("owner:42");

        verify(values).get("tenant-cache-version:" + tenantA + ":user:42");

        verify(values).get("tenant-cache-version:" + tenantB + ":user:42");
    }

    @Test
    void invalidationUpdatesTenantAndAdminVersions() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);

        @SuppressWarnings("unchecked")
        ValueOperations<String, String> values = mock(ValueOperations.class);

        when(redis.opsForValue()).thenReturn(values);

        TenantCacheVersionService service = new TenantCacheVersionService(redis);

        UUID tenant = UUID.randomUUID();
        TenantContext.setTenantId(tenant);

        service.invalidate(42L);

        verify(values).increment("tenant-cache-version:" + tenant + ":user:42");

        verify(values).increment("tenant-cache-version:" + tenant + ":global");

        verify(values).increment("tenant-cache-version:public:global");
    }
}
