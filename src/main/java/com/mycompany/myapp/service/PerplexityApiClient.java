package com.mycompany.myapp.service;

import com.mycompany.myapp.service.dto.ApplicationSettingsDTO;
import com.mycompany.myapp.service.dto.PerplexityRequest;
import com.mycompany.myapp.service.dto.PerplexityResponse;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class PerplexityApiClient {

    private static final URI ENDPOINT = URI.create("https://api.perplexity.ai/v1/agent");

    private static final DateTimeFormatter SEARCH_DATE = DateTimeFormatter.ofPattern("MM/dd/uuuu", Locale.ROOT);

    // Структура JSON, которую должна вернуть Perplexity
    private static final String SCHEMA = """
    {
      "type": "object",
      "additionalProperties": false,
      "required": ["updates"],
      "properties": {
        "updates": {
          "type": "array",
          "items": {
            "type": "object",
            "additionalProperties": false,
            "required": ["sourceId", "description"],
            "properties": {
              "sourceId": {"type": "integer"},
              "description": {"type": "string"}
            }
          }
        }
      }
    }
    """;

    private final ObjectMapper mapper;

    private final String apiKey;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public PerplexityApiClient(ObjectMapper mapper, @Value("${PERPLEXITY_API_KEY:}") String apiKey) {
        this.mapper = mapper;
        this.apiKey = apiKey.strip();
    }

    // Отправка запроса в Perplexity
    public PerplexityResponse analyze(PerplexityRequest competitor, String prompt, ApplicationSettingsDTO settings, LocalDate today) {
        if (apiKey.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Ключ Perplexity не настроен");
        }

        // Формируем тело запроса с использованием настроек из БД
        var body = buildBody(prompt, settings, today);

        var request = HttpRequest.newBuilder(ENDPOINT)
            .timeout(Duration.ofSeconds(50))
            .header("Authorization", "Bearer " + apiKey)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
            .build();

        try {
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Perplexity вернул HTTP " + response.statusCode());
            }

            return parseResponse(competitor, mapper.readTree(response.body()), settings, today);
        } catch (HttpTimeoutException ex) {
            throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "Истекло время ожидания Perplexity");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();

            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Ожидание ответа прервано");
        } catch (IOException | JacksonException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Не удалось получить или прочитать ответ Perplexity");
        }
    }

    // Формирование тела запроса по актуальным настройкам
    Map<String, Object> buildBody(String prompt, ApplicationSettingsDTO settings, LocalDate today) {
        // Нижняя граница периода поиска
        String searchAfterDate = SEARCH_DATE.format(today.minusDays(settings.perplexitySearchDays()));

        // Настройки веб-поиска
        var searchTool = Map.of(
            "type",
            "web_search",

            "search_type",
            "fast",

            "max_results",
            Math.min(10, settings.perplexityMaxNews() + 1),

            "filters",
            Map.of("search_after_date_filter", searchAfterDate)
        );

        // Основные параметры запроса
        return Map.of(
            "effort",
            settings.perplexityEffort(),

            "input",
            prompt,

            "tools",
            List.of(searchTool),

            "max_steps",
            1,

            "max_output_tokens",
            settings.perplexityMaxTokens(),

            "store",
            false,

            "response_format",
            Map.of("type", "json_schema", "json_schema", Map.of("name", "competitor_news", "schema", mapper.readTree(SCHEMA)))
        );
    }

    // Обработка и проверка ответа Perplexity
    PerplexityResponse parseResponse(PerplexityRequest competitor, JsonNode root, ApplicationSettingsDTO settings, LocalDate today) {
        if (root == null || !"completed".equals(root.path("status").asString(""))) {
            throw invalidResponse();
        }

        Map<Integer, JsonNode> searchResults = new HashMap<>();

        boolean searchPerformed = false;

        StringBuilder answer = new StringBuilder();

        // Получаем результаты поиска и ответ модели
        for (JsonNode item : root.path("output")) {
            switch (item.path("type").asString("")) {
                case "search_results" -> {
                    if (!item.path("results").isArray()) {
                        throw invalidResponse();
                    }

                    searchPerformed = true;

                    for (JsonNode result : item.path("results")) {
                        if (result.path("id").isIntegralNumber()) {
                            searchResults.put(result.path("id").intValue(), result);
                        }
                    }
                }
                case "message" -> {
                    for (JsonNode part : item.path("content")) {
                        if ("output_text".equals(part.path("type").asString(""))) {
                            answer.append(part.path("text").asString(""));
                        }
                    }
                }
                default -> {
                }
            }
        }

        if (!searchPerformed || answer.isEmpty()) {
            throw invalidResponse();
        }

        JsonNode data = mapper.readTree(answer.toString());

        // Проверяем структуру и максимальное количество новостей
        if (data == null || !data.path("updates").isArray() || data.path("updates").size() > settings.perplexityMaxNews()) {
            throw invalidResponse();
        }

        var updates = new ArrayList<PerplexityResponse.Update>();

        var sources = new ArrayList<PerplexityResponse.Source>();

        var newsMd = new StringBuilder();

        var sourcesMd = new StringBuilder();

        // Вычисляем период поиска на основании настроек
        LocalDate firstDay = today.minusDays(settings.perplexitySearchDays() - 1L);

        for (JsonNode update : data.path("updates")) {
            if (!update.path("sourceId").isIntegralNumber() || !update.path("description").isString()) {
                throw invalidResponse();
            }

            // Находим источник среди результатов веб-поиска
            JsonNode source = searchResults.get(update.path("sourceId").intValue());

            String description = update.path("description").asString("").strip();

            if (source == null || description.isEmpty()) {
                throw invalidResponse();
            }

            String title = source.path("title").asString("").strip();

            String url = source.path("url").asString("").strip();

            String date = source.path("date").asString("");

            // Проверяем дату публикации
            LocalDate published;

            try {
                published = LocalDate.parse(date);
            } catch (DateTimeParseException ex) {
                continue;
            }

            // Исключаем старые публикации и будущие даты
            if (published.isBefore(firstDay) || published.isAfter(today)) {
                continue;
            }

            // Проверяем название и ссылку источника
            if (title.isEmpty() || !validWebUrl(url)) {
                throw invalidResponse();
            }

            int number = sources.size() + 1;

            sources.add(new PerplexityResponse.Source(title, url));

            updates.add(new PerplexityResponse.Update(title, description, date, List.of(number)));

            // Формируем Markdown с новостями
            newsMd
                .append("- **")
                .append(date)
                .append(" — ")
                .append(title)
                .append("**. ")
                .append(description)
                .append(" [")
                .append(number)
                .append("]\n");

            // Формируем список источников
            sourcesMd.append(number).append(". ").append(title).append(" — <").append(url).append(">\n");
        }

        String period = "с %s по %s".formatted(firstDay, today);

        String summary = updates.isEmpty()
            ? "За период " + period + " подтверждённых публикаций с датой не найдено."
            : "Найдено публикаций за период " + period + " — " + updates.size() + ".";

        // Формируем итоговый Markdown
        String markdown = """
        # %s

        ## Общая информация
        - Сайт: %s
        - Отрасль: %s

        ## Последние обновления
        %s

        %s
        ## Источники
        %s
        """.formatted(
            competitor.competitorName(),
            competitor.websiteUrl(),
            competitor.industry(),
            summary,
            newsMd,
            sources.isEmpty() ? "Нет подтверждённых источников." : sourcesMd
        );

        return new PerplexityResponse(competitor.competitorName(), Instant.now().toString(), false, summary, updates, sources, markdown);
    }

    // Проверка корректности URL
    private static boolean validWebUrl(String url) {
        try {
            URI uri = URI.create(url);

            return uri.getHost() != null && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static ResponseStatusException invalidResponse() {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Perplexity вернул неполный ответ или неподтверждённый источник");
    }
}
