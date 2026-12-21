package com.mycompany.myapp.service;

import com.mycompany.myapp.multitenancy.TenantContext;
import com.mycompany.myapp.security.SecurityUtils;
import com.mycompany.myapp.service.dto.PerplexityDraft;
import com.mycompany.myapp.service.dto.PerplexityRequest;
import com.mycompany.myapp.service.dto.PerplexityResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
public class PerplexityDraftService {

    // Срок хранения черновика
    private static final Duration DRAFT_TTL = Duration.ofMinutes(30);

    private static final String KEY_PREFIX = "perplexity:draft:";

    private final StringRedisTemplate redisTemplate;

    private final ObjectMapper objectMapper;

    public PerplexityDraftService(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    // Создание нового черновика
    public PerplexityDraft createDraft(
        Long competitorId,
        PerplexityRequest competitor,
        PerplexityResponse report,
        String originalReport,
        String previousResponseId
    ) {
        UUID draftId = UUID.randomUUID();

        String tenantId = requireTenantId();

        Long userId = requireCurrentUserId();

        String now = Instant.now().toString();

        PerplexityDraft draft = new PerplexityDraft(
            draftId,
            competitorId,
            tenantId,
            userId,
            competitor,
            report,
            List.of(),
            previousResponseId,
            originalReport,
            now,
            now
        );

        String key = buildKey(tenantId, userId, competitorId, draftId);

        redisTemplate.opsForValue().set(key, serialize(draft), DRAFT_TTL);

        return draft;
    }

    // Получение черновика текущего пользователя
    public PerplexityDraft getDraft(Long competitorId, UUID draftId) {
        String tenantId = requireTenantId();

        Long userId = requireCurrentUserId();

        String key = buildKey(tenantId, userId, competitorId, draftId);

        String json = redisTemplate.opsForValue().get(key);

        if (json == null) {
            throw draftNotFound();
        }

        PerplexityDraft draft = deserialize(json);

        // Дополнительная проверка принадлежности черновика
        validateOwnership(draft, tenantId, userId, competitorId, draftId);

        return draft;
    }

    // Обновление существующего черновика
    public void updateDraft(PerplexityDraft draft) {
        String tenantId = requireTenantId();

        Long userId = requireCurrentUserId();

        validateOwnership(draft, tenantId, userId, draft.competitorId(), draft.draftId());

        String key = buildKey(tenantId, userId, draft.competitorId(), draft.draftId());

        // Обновляем только существующий черновик
        Boolean updated = redisTemplate.opsForValue().setIfPresent(key, serialize(draft), DRAFT_TTL);

        if (!Boolean.TRUE.equals(updated)) {
            throw draftNotFound();
        }
    }

    // Удаление черновика
    public void deleteDraft(Long competitorId, UUID draftId) {
        String tenantId = requireTenantId();

        Long userId = requireCurrentUserId();

        String key = buildKey(tenantId, userId, competitorId, draftId);

        redisTemplate.delete(key);
    }

    // Формирование уникального ключа Redis
    private String buildKey(String tenantId, Long userId, Long competitorId, UUID draftId) {
        return KEY_PREFIX + tenantId + ":" + userId + ":" + competitorId + ":" + draftId;
    }

    // Определение текущей организации
    private String requireTenantId() {
        if (!TenantContext.hasTenant()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Организация не определена");
        }

        return TenantContext.getTenantIdentifier();
    }

    // Определение текущего пользователя
    private Long requireCurrentUserId() {
        return SecurityUtils.getCurrentUserId().orElseThrow(() ->
            new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Пользователь не авторизован")
        );
    }

    // Проверка принадлежности черновика
    private void validateOwnership(PerplexityDraft draft, String tenantId, Long userId, Long competitorId, UUID draftId) {
        if (
            draft == null ||
            !tenantId.equals(draft.tenantId()) ||
            !userId.equals(draft.userId()) ||
            !competitorId.equals(draft.competitorId()) ||
            !draftId.equals(draft.draftId())
        ) {
            throw draftNotFound();
        }
    }

    // Преобразование объекта в JSON
    private String serialize(PerplexityDraft draft) {
        try {
            return objectMapper.writeValueAsString(draft);
        } catch (JacksonException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Не удалось сформировать черновик");
        }
    }

    // Преобразование JSON обратно в объект
    private PerplexityDraft deserialize(String json) {
        try {
            return objectMapper.readValue(json, PerplexityDraft.class);
        } catch (JacksonException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Не удалось прочитать черновик");
        }
    }

    private ResponseStatusException draftNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Черновик не найден или срок его действия истёк");
    }
}
