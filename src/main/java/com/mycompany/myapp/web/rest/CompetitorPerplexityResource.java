package com.mycompany.myapp.web.rest;

import com.mycompany.myapp.service.CompetitorService;
import com.mycompany.myapp.service.PerplexityDraftService;
import com.mycompany.myapp.service.PerplexityService;
import com.mycompany.myapp.service.dto.PerplexityChatRequest;
import com.mycompany.myapp.service.dto.PerplexityDraft;
import com.mycompany.myapp.service.dto.PerplexityDraftResponse;
import com.mycompany.myapp.service.dto.PerplexityResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/competitors/{id}/perplexity-details")
public class CompetitorPerplexityResource {

    public enum Start {
        SAVED,
        MOCK,
        LIVE,
    }

    private final CompetitorService competitors;
    private final PerplexityService perplexity;
    private final PerplexityDraftService drafts;
    private final ObjectMapper mapper;

    public CompetitorPerplexityResource(
        CompetitorService competitors,
        PerplexityService perplexity,
        PerplexityDraftService drafts,
        ObjectMapper mapper
    ) {
        this.competitors = competitors;
        this.perplexity = perplexity;
        this.drafts = drafts;
        this.mapper = mapper;
    }

    @GetMapping
    public ResponseEntity<PerplexityResponse> getDetails(@PathVariable Long id) {
        var report = competitors.findPerplexityDetails(id).map(this::readReport);
        return ResponseEntity.status(report.isPresent() ? HttpStatus.OK : HttpStatus.NO_CONTENT)
            .cacheControl(CacheControl.noStore())
            .header("X-Perplexity-Live", Boolean.toString(perplexity.liveAvailable()))
            .body(report.orElse(null));
    }

    @PostMapping("/drafts")
    public PerplexityDraftResponse create(@PathVariable Long id, @RequestParam(defaultValue = "SAVED") Start mode) {
        drafts.checkContext();
        var snapshot = competitors.preparePerplexityDraft(id);
        var report = switch (mode) {
            case SAVED -> {
                if (snapshot.originalReport() == null) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Нет сохранённого анализа");
                }
                yield readReport(snapshot.originalReport());
            }
            case MOCK, LIVE -> perplexity.newAnalysis(snapshot.request(), mode == Start.LIVE);
        };
        return PerplexityDraftResponse.from(drafts.createDraft(id, snapshot, report));
    }

    @GetMapping("/drafts/{draftId}")
    public PerplexityDraftResponse getDraft(@PathVariable Long id, @PathVariable UUID draftId) {
        return PerplexityDraftResponse.from(checked(drafts.getDraft(id, draftId)));
    }

    @PostMapping("/drafts/{draftId}/messages")
    public PerplexityDraftResponse message(
        @PathVariable Long id,
        @PathVariable UUID draftId,
        @Valid @RequestBody PerplexityChatRequest input,
        @RequestParam(defaultValue = "false") boolean allowLive
    ) {
        return drafts.withDraft(id, draftId, draft -> {
            var updated = perplexity.reply(checked(draft), input.message().strip(), allowLive);
            drafts.updateDraft(updated);
            return PerplexityDraftResponse.from(updated);
        });
    }

    @PutMapping("/drafts/{draftId}/save")
    public PerplexityResponse save(@PathVariable Long id, @PathVariable UUID draftId) {
        return drafts.withDraft(id, draftId, draft -> {
            if (draft.report().mock() && draft.originalReport() != null && !readReport(draft.originalReport()).mock()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Тестовый результат не заменяет реальный отчёт");
            }
            competitors.savePerplexityDetails(draft, mapper.writeValueAsString(draft.report()));
            drafts.deleteDraft(id, draftId);
            return draft.report();
        });
    }

    @DeleteMapping("/drafts/{draftId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@PathVariable Long id, @PathVariable UUID draftId) {
        drafts.withDraft(id, draftId, draft -> {
            drafts.deleteDraft(id, draftId);
            return null;
        });
    }

    private PerplexityDraft checked(PerplexityDraft draft) {
        var current = competitors.preparePerplexityDraft(draft.competitorId());
        if (!current.equals(new CompetitorService.PerplexitySnapshot(draft.ownerId(), draft.competitor(), draft.originalReport()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Карточка изменилась");
        }
        return draft;
    }

    private PerplexityResponse readReport(String json) {
        return mapper.readValue(json, PerplexityResponse.class);
    }
}
