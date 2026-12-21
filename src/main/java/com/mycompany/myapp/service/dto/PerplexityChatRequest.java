package com.mycompany.myapp.service.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PerplexityChatRequest(
    @NotBlank(message = "Сообщение не может быть пустым")
    @Size(max = 2000, message = "Сообщение не должно превышать 2000 символов")
    String message
) {}
