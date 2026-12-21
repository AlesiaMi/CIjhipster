package com.mycompany.myapp.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.mycompany.myapp.domain.Competitor;
import com.mycompany.myapp.domain.User;
import com.mycompany.myapp.domain.enumeration.ManagerPermissionType;
import com.mycompany.myapp.multitenancy.TenantContext;
import com.mycompany.myapp.repository.CompetitorRepository;
import com.mycompany.myapp.service.dto.*;
import com.mycompany.myapp.web.rest.CompetitorPerplexityResource;
import com.mycompany.myapp.web.rest.CompetitorPerplexityResource.Start;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class PerplexityDraftTest {

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final PerplexityApiClient client = new PerplexityApiClient(mapper, "");
    private final UUID tenant = UUID.randomUUID();
    private final PerplexityRequest request = new PerplexityRequest("BBC", "https://example.org", "news");
    private final ApplicationSettingsDTO settings = new ApplicationSettingsDTO("News", true, 2, 30, 600, "fast", 1L);
    private final PerplexityResponse report = PerplexityApiClient.render(
        request,
        false,
        "Saved",
        List.of(
            new PerplexityResponse.Update("A", "First", "2026-12-10", List.of(1)),
            new PerplexityResponse.Update("B", "Second", "2026-12-09", List.of(2))
        ),
        List.of(new PerplexityResponse.Source("A", "https://example.org/a"), new PerplexityResponse.Source("B", "https://example.org/b"))
    );

    private PerplexityDraft draft() {
        return new PerplexityDraft(UUID.randomUUID(), 7L, tenant.toString(), 5L, 5L, request, report, report, List.of(), null, "now");
    }

    private JsonNode response(String answer) {
        return mapper.valueToTree(
            Map.of(
                "status",
                "completed",
                "output",
                List.of(Map.of("type", "message", "content", List.of(Map.of("type", "output_text", "text", answer))))
            )
        );
    }

    @Test
    void followUpUsesLocalContextAndOnlyVerifiedSources() {
        var draft = draft().withReply("Сократи", report);
        var body = client.buildReplyBody(draft, "Оставь вторую", settings);
        assertEquals("none", body.get("tool_choice"));
        assertEquals(List.of(), body.get("tools"));
        assertEquals(false, body.get("store"));
        var context = mapper.readTree((String) body.get("input"));
        assertEquals("Сократи", context.at("/history/0/content").asString());
        assertEquals("Saved", context.at("/history/1/content").asString());
        assertEquals("Оставь вторую", context.path("question").asString());
        assertFalse(context.has("tenantId"));
        var result = client.parseReply(draft, response("{\"summary\":\"Только B\",\"sourceIds\":[2]}"));
        assertEquals(List.of(report.sources().get(1)), result.sources());
        assertEquals(List.of(1), result.latestUpdates().getFirst().sourceIndexes());
        assertTrue(result.markdown().contains("Только B"));
        assertFalse(result.markdown().contains("example.org/a"));
        for (String invalid : List.of("not-json", "{\"summary\":\"x\",\"sourceIds\":[3]}", "{\"summary\":\"x\",\"sourceIds\":[1,1]}")) {
            assertThrows(ResponseStatusException.class, () -> client.parseReply(draft, response(invalid)));
        }
    }

    @Test
    void paidReplyRequiresConsentAndCurrentSettings() {
        var api = mock(PerplexityApiClient.class);
        var config = mock(ApplicationSettingsService.class);
        var service = new PerplexityService(api, config, true);
        var draft = draft();
        when(api.configured()).thenReturn(true);
        when(config.getSettings()).thenReturn(new ApplicationSettingsDTO("News", false, 2, 30, 600, "fast", 2L), settings);
        assertThrows(ResponseStatusException.class, () -> service.reply(draft, "Question", false));
        assertThrows(ResponseStatusException.class, () -> service.reply(draft, "Question", true));
        verify(api, never()).refine(any(), any(), any());
        when(api.refine(draft, "Question", settings)).thenReturn(report);
        assertEquals(2, service.reply(draft, "Question", true).messages().size());
        verify(api, times(1)).refine(draft, "Question", settings);
    }

    @Test
    void saveRechecksPermissionAndRejectsChangedReport() {
        var repo = mock(CompetitorRepository.class);
        var access = mock(ManagerAccessService.class);
        var cache = mock(TenantCacheVersionService.class);
        var service = new CompetitorService(repo, null, null, cache, access, null);
        var entity = new Competitor();
        var user = new User();
        user.setId(5L);
        entity.setOwner(user);
        entity.setCompetitorName(request.competitorName());
        entity.setIndustry(request.industry());
        entity.setWebsiteUrl(request.websiteUrl());
        when(repo.findForReportSave(7L)).thenReturn(Optional.of(entity));
        when(access.canView(5L)).thenReturn(true);
        var draft = draft();
        assertEquals(
            403,
            assertThrows(ResponseStatusException.class, () -> service.savePerplexityDetails(draft, "x"))
                .getStatusCode()
                .value()
        );
        when(access.hasPermission(5L, ManagerPermissionType.COMPETITORS_EDIT)).thenReturn(true);
        entity.setPerplexityDetails("Other");
        assertEquals(
            409,
            assertThrows(ResponseStatusException.class, () -> service.savePerplexityDetails(draft, "x"))
                .getStatusCode()
                .value()
        );
        verify(repo, never()).save(any());
        entity.setPerplexityDetails(null);
        service.savePerplexityDetails(draft, "Confirmed");
        assertEquals("Confirmed", entity.getPerplexityDetails());
        verify(cache).invalidateAfterCommit(5L);
    }

    private void login(long userId) {
        var jwt = Jwt.withTokenValue("test").header("alg", "none").claim("userId", userId).subject("demo").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "TEST_REDIS_PORT", matches = "[0-9]+")
    void redisDraftLifecycleAndIsolation() {
        var connection = new LettuceConnectionFactory("127.0.0.1", Integer.parseInt(System.getenv("TEST_REDIS_PORT")));
        connection.afterPropertiesSet();
        try {
            var redis = new StringRedisTemplate(connection);
            var drafts = new PerplexityDraftService(redis, mapper);
            var competitors = mock(CompetitorService.class);
            var api = mock(PerplexityApiClient.class);
            var resource = new CompetitorPerplexityResource(competitors, new PerplexityService(api, null, false), drafts, mapper);
            TenantContext.setTenantId(tenant);
            login(5L);
            when(competitors.preparePerplexityDraft(7L)).thenReturn(new CompetitorService.PerplexitySnapshot(5L, request, null));
            var id = resource.create(7L, Start.MOCK).draftId();
            String key = "perplexity:draft:" + tenant + ":5:7:" + id;
            assertTrue(redis.getExpire(key) > 1700);
            login(6L);
            assertThrows(ResponseStatusException.class, () -> resource.getDraft(7L, id));
            login(5L);
            TenantContext.setTenantId(UUID.randomUUID());
            assertThrows(ResponseStatusException.class, () -> resource.save(7L, id));
            TenantContext.setTenantId(tenant);
            assertThrows(ResponseStatusException.class, () -> resource.getDraft(8L, id));
            var revised = resource.message(7L, id, new PerplexityChatRequest("Уточни"), false);
            assertEquals(2, revised.messages().size());
            assertFalse(mapper.writeValueAsString(revised.report()).contains("Уточни"));
            assertThrows(ResponseStatusException.class, () -> drafts.withDraft(7L, id, d -> resource.save(7L, id)));
            assertEquals(revised, resource.getDraft(7L, id));
            verify(competitors, never()).savePerplexityDetails(any(), any());
            resource.cancel(7L, id);
            assertFalse(redis.hasKey(key));
            verify(competitors, never()).savePerplexityDetails(any(), any());
            var next = resource.create(7L, Start.MOCK);
            resource.save(7L, next.draftId());
            verify(competitors).savePerplexityDetails(any(), eq(mapper.writeValueAsString(next.report())));
            assertThrows(ResponseStatusException.class, () -> resource.getDraft(7L, next.draftId()));
            when(competitors.preparePerplexityDraft(7L)).thenReturn(
                new CompetitorService.PerplexitySnapshot(5L, request, mapper.writeValueAsString(report))
            );
            var copy = resource.create(7L, Start.SAVED);
            assertEquals(report, copy.report());
            resource.cancel(7L, copy.draftId());
            var test = resource.create(7L, Start.MOCK);
            assertThrows(ResponseStatusException.class, () -> resource.save(7L, test.draftId()));
            resource.cancel(7L, test.draftId());
            verifyNoInteractions(api);
        } finally {
            TenantContext.clear();
            SecurityContextHolder.clearContext();
            connection.destroy();
        }
    }
}
