package com.mycompany.myapp.service.dto;

import java.util.List;
import java.util.UUID;

public record PerplexityDraft(
    UUID draftId,

    Long competitorId,

    String tenantId,

    Long userId,

    PerplexityRequest competitor,

    PerplexityResponse report,

    List<PerplexityChatMessage> messages,

    String previousResponseId,

    String originalReport,

    String createdAt,

    String updatedAt
) {
    public PerplexityDraft {
        messages = List.copyOf(messages);
    }
}
