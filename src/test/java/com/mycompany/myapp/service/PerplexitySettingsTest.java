package com.mycompany.myapp.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.mycompany.myapp.service.dto.ApplicationSettingsDTO;
import com.mycompany.myapp.service.dto.PerplexityRequest;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

class PerplexitySettingsTest {

    private final PerplexityRequest request = new PerplexityRequest("Example", "https://example.org", "IT");

    private final LocalDate today = LocalDate.of(2026, 12, 16);

    private final JsonMapper mapper = JsonMapper.builder().build();

    private final PerplexityApiClient client = new PerplexityApiClient(mapper, "");

    // Создание тестовых настроек
    private static ApplicationSettingsDTO settings(boolean live, int news, int days, long version) {
        return new ApplicationSettingsDTO("Задание " + version + " (100%)", live, news, days, 450, "low", version);
    }

    // Тест 1. Проверяем блокировку платных запросов
    @Test
    void eitherSwitchCanBlockPaidRequests() {
        var config = mock(ApplicationSettingsService.class);

        var api = mock(PerplexityApiClient.class);

        when(config.getSettings()).thenReturn(settings(false, 2, 30, 1));
        when(api.configured()).thenReturn(true);
        var disabled = new PerplexityService(api, config, false);
        var enabled = new PerplexityService(api, config, true);
        assertTrue(enabled.newAnalysis(request, false).mock());
        assertThrows(ResponseStatusException.class, () -> disabled.newAnalysis(request, true));
        assertThrows(ResponseStatusException.class, () -> enabled.newAnalysis(request, true));
        verify(api, never()).analyze(any(), any(), any(), any());
    }

    // Тест 2. Проверяем применение настроек без перезапуска
    @Test
    void nextAnalysisReadsTheNewSettingsWithoutRestart() {
        var config = mock(ApplicationSettingsService.class);

        var api = mock(PerplexityApiClient.class);

        var first = settings(true, 2, 30, 0);

        var second = settings(true, 3, 7, 1);

        when(config.getSettings()).thenReturn(first, second);
        when(api.configured()).thenReturn(true);

        // Создаём один экземпляр сервиса
        var service = new PerplexityService(api, config, true);

        // Последовательно выполняем два анализа
        service.newAnalysis(request, true);

        service.newAnalysis(request, true);

        // Настройки должны быть получены дважды
        verify(config, times(2)).getSettings();

        var prompt = ArgumentCaptor.forClass(String.class);

        // Проверяем первый запрос
        verify(api).analyze(eq(request), prompt.capture(), eq(first), any(LocalDate.class));

        assertTrue(prompt.getValue().contains(first.perplexityPrompt()));

        assertTrue(prompt.getValue().contains("Максимум публикаций — 2."));

        // Проверяем второй запрос
        verify(api).analyze(eq(request), prompt.capture(), eq(second), any(LocalDate.class));

        assertTrue(prompt.getValue().contains(second.perplexityPrompt()));

        assertTrue(prompt.getValue().contains("Максимум публикаций — 3."));
    }

    // Тест 3. Проверяем параметры HTTP-запроса
    @Test
    void requestUsesConfiguredLimitsAndDates() {
        var config = settings(true, 3, 7, 1);

        String prompt = PerplexityService.buildPrompt(request, config, today);

        assertTrue(prompt.contains("с 2026-12-10 по 2026-12-16"));

        var body = client.buildBody(prompt, config, today);

        // Проверка параметров запроса
        assertEquals(prompt, body.get("input"));

        assertEquals(450, body.get("max_output_tokens"));

        assertEquals("low", body.get("effort"));

        assertEquals(1, body.get("max_steps"));

        assertEquals(false, body.get("store"));

        var tool = (Map<?, ?>) ((List<?>) body.get("tools")).get(0);

        assertEquals(4, tool.get("max_results"));

        assertEquals(Map.of("search_after_date_filter", "12/09/2026"), tool.get("filters"));
    }

    // Тест 4. Проверяем фильтрацию новостей
    @Test
    void responseRespectsTheDateRangeAndNewsLimit() {
        var updates = List.of(
            Map.of("sourceId", 1, "description", "Первая"),
            Map.of("sourceId", 2, "description", "Вторая"),
            Map.of("sourceId", 3, "description", "Третья")
        );

        String answer = mapper.writeValueAsString(Map.of("updates", updates));

        // Имитируем результаты веб-поиска
        var results = List.of(
            Map.of("id", 1, "title", "A", "date", "2026-12-16", "url", "https://example.org/a"),
            Map.of("id", 2, "title", "B", "date", "2026-12-10", "url", "https://example.org/b"),
            Map.of("id", 3, "title", "C", "date", "2026-12-09", "url", "https://example.org/c")
        );

        // Имитируем полный ответ Perplexity
        var root = mapper.readTree(
            mapper.writeValueAsString(
                Map.of(
                    "status",
                    "completed",
                    "output",
                    List.of(
                        Map.of("type", "search_results", "results", results),
                        Map.of("type", "message", "content", List.of(Map.of("type", "output_text", "text", answer)))
                    )
                )
            )
        );

        // Период поиска — 7 дней
        var report = client.parseResponse(request, root, settings(true, 3, 7, 1), today);

        // Должны остаться две новости
        assertEquals(2, report.latestUpdates().size());

        assertEquals(2, report.sources().size());

        // Проверяем Markdown
        assertTrue(report.markdown().contains("2026-12-10"));

        assertFalse(report.markdown().contains("2026-12-09"));

        // Меняем период поиска на один день
        assertEquals(
            1,
            client
                .parseResponse(request, root, settings(true, 3, 1, 2), today)
                .latestUpdates()
                .size()
        );

        // Проверяем превышение лимита новостей
        assertThrows(ResponseStatusException.class, () -> client.parseResponse(request, root, settings(true, 2, 7, 3), today));
    }
}
