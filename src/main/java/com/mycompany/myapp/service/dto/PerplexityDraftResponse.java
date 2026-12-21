package com.mycompany.myapp.service.dto;

import java.util.List;
import java.util.UUID;

public record PerplexityDraftResponse(
    UUID draftId,

    Long competitorId,

    PerplexityResponse report,

    List<PerplexityChatMessage> messages,

    String updatedAt
) {
    public static PerplexityDraftResponse from(PerplexityDraft draft) {
        return new PerplexityDraftResponse(draft.draftId(), draft.competitorId(), draft.report(), draft.messages(), draft.updatedAt());
    }
}
