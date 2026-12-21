package com.mycompany.myapp.service.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ApplicationSettingsDTO(
    @NotBlank @Size(max = 10000) String perplexityPrompt,

    @NotNull Boolean perplexityLiveEnabled,

    @NotNull @Min(1) @Max(10) Integer perplexityMaxNews,

    @NotNull @Min(1) @Max(365) Integer perplexitySearchDays,

    @NotNull @Min(100) @Max(8000) Integer perplexityMaxTokens,

    @NotBlank @Pattern(regexp = "fast|low|medium|high") String perplexityEffort,

    @NotNull @Min(0) Long version
) {}
