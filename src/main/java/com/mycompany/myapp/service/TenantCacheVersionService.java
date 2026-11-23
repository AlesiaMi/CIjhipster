package com.mycompany.myapp.service;

import com.mycompany.myapp.multitenancy.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class TenantCacheVersionService {

    private static final Logger LOG = LoggerFactory.getLogger(TenantCacheVersionService.class);

    private static final String CACHE_VERSION_PREFIX = "tenant-cache-version:";

    private final StringRedisTemplate redisTemplate;

    public TenantCacheVersionService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public long getVersion(Long ownerId) {
        String value = redisTemplate.opsForValue().get(versionKey(ownerId));

        if (value == null) {
            return 0L;
        }

        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            LOG.warn("Invalid tenant cache version '{}' for owner {}", value, ownerId);
            return 0L;
        }
    }

    public String namespace(Long ownerId) {
        String tenant = TenantContext.getTenantIdentifier();
        long version = getVersion(ownerId);

        String scope = ownerId == null ? "global" : "owner:" + ownerId;

        return "tenant:" + tenant + ":" + scope + ":v" + version;
    }

    public void invalidateAfterCommit(Long ownerId) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        invalidate(ownerId);
                    }
                }
            );
        } else {
            invalidate(ownerId);
        }
    }

    /**
     * Инвалидирует кэш конкретного владельца и глобальный ADMIN-кэш.
     */

    public void invalidate(Long ownerId) {
        if (ownerId != null) {
            Long userVersion = redisTemplate.opsForValue().increment(versionKey(ownerId));

            LOG.debug("Tenant cache invalidated for owner {}. New version: {}", ownerId, userVersion);
        }

        Long globalVersion = redisTemplate.opsForValue().increment(versionKey(null));

        LOG.debug("Tenant global cache invalidated. Version: {}", globalVersion);

        // Invalidate aggregate ADMIN cache as well.
        if (TenantContext.hasTenant()) {
            redisTemplate.opsForValue().increment(CACHE_VERSION_PREFIX + "public:global");
        }
    }

    public void invalidateGlobal() {
        redisTemplate.opsForValue().increment(versionKey(null));

        if (TenantContext.hasTenant()) {
            redisTemplate.opsForValue().increment(CACHE_VERSION_PREFIX + "public:global");
        }
    }

    private String versionKey(Long ownerId) {
        String tenant = TenantContext.getTenantIdentifier();

        String scope = ownerId == null ? "global" : "user:" + ownerId;

        return CACHE_VERSION_PREFIX + tenant + ":" + scope;
    }
}
