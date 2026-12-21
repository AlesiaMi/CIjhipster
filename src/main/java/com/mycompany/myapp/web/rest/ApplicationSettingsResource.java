package com.mycompany.myapp.web.rest;

import com.mycompany.myapp.service.ApplicationSettingsService;
import com.mycompany.myapp.service.dto.ApplicationSettingsDTO;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/application-settings")
@PreAuthorize("hasAuthority('ROLE_ADMIN')")
public class ApplicationSettingsResource {

    private final ApplicationSettingsService settingsService;

    public ApplicationSettingsResource(ApplicationSettingsService settingsService) {
        this.settingsService = settingsService;
    }

    @GetMapping
    public ApplicationSettingsDTO getSettings() {
        return settingsService.getSettings();
    }

    @PutMapping
    public ApplicationSettingsDTO updateSettings(@Valid @RequestBody ApplicationSettingsDTO dto) {
        return settingsService.updateSettings(dto);
    }
}
