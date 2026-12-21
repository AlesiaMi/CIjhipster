package com.mycompany.myapp.service;

import com.mycompany.myapp.domain.ApplicationSettings;
import com.mycompany.myapp.repository.ApplicationSettingsRepository;
import com.mycompany.myapp.service.dto.ApplicationSettingsDTO;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class ApplicationSettingsService {

    private static final Long SETTINGS_ID = 1L;

    private final ApplicationSettingsRepository repository;

    public ApplicationSettingsService(ApplicationSettingsRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public ApplicationSettingsDTO getSettings() {
        return toDto(getEntity());
    }

    public ApplicationSettingsDTO updateSettings(ApplicationSettingsDTO dto) {
        ApplicationSettings settings = getEntity();

        if (!settings.getVersion().equals(dto.version())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Настройки уже изменены. Обновите страницу.");
        }

        settings.setPerplexityPrompt(dto.perplexityPrompt().strip());
        settings.setPerplexityLiveEnabled(dto.perplexityLiveEnabled());
        settings.setPerplexityMaxNews(dto.perplexityMaxNews());
        settings.setPerplexitySearchDays(dto.perplexitySearchDays());
        settings.setPerplexityMaxTokens(dto.perplexityMaxTokens());
        settings.setPerplexityEffort(dto.perplexityEffort());

        return toDto(repository.saveAndFlush(settings));
    }

    private ApplicationSettings getEntity() {
        return repository
            .findById(SETTINGS_ID)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Настройки приложения отсутствуют"));
    }

    private ApplicationSettingsDTO toDto(ApplicationSettings settings) {
        return new ApplicationSettingsDTO(
            settings.getPerplexityPrompt(),
            settings.isPerplexityLiveEnabled(),
            settings.getPerplexityMaxNews(),
            settings.getPerplexitySearchDays(),
            settings.getPerplexityMaxTokens(),
            settings.getPerplexityEffort(),
            settings.getVersion()
        );
    }
}
