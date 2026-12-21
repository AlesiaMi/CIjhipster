package com.mycompany.myapp.service.dto;

import java.time.Instant;

public record PerplexityChatMessage(String role, String content, String createdAt) {
    public static PerplexityChatMessage user(String content) {
        return new PerplexityChatMessage("user", content, Instant.now().toString());
    }

    public static PerplexityChatMessage assistant(String content) {
        return new PerplexityChatMessage("assistant", content, Instant.now().toString());
    }
}
