package com.mycompany.myapp.service.dto;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Server-side only. Evidence and the original database value never come from the browser. */
public record PerplexityDraft(
    UUID draftId,
    Long competitorId,
    String tenantId,
    Long userId,
    Long ownerId,
    PerplexityRequest competitor,
    PerplexityResponse evidence,
    PerplexityResponse report,
    List<PerplexityChatMessage> messages,
    String originalReport,
    String updatedAt
) {
    public PerplexityDraft {
        messages = List.copyOf(messages);
    }

    public PerplexityDraft withReply(String question, PerplexityResponse revised) {
        var history = new ArrayList<>(messages);
        history.add(PerplexityChatMessage.user(question));
        history.add(PerplexityChatMessage.assistant(revised.summary()));
        return new PerplexityDraft(
            draftId,
            competitorId,
            tenantId,
            userId,
            ownerId,
            competitor,
            evidence,
            revised,
            history,
            originalReport,
            Instant.now().toString()
        );
    }
}
