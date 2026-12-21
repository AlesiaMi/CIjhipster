package com.mycompany.myapp.web.rest;

import com.mycompany.myapp.service.CompetitorService;
import com.mycompany.myapp.service.PerplexityService;
import com.mycompany.myapp.service.dto.PerplexityRequest;
import com.mycompany.myapp.service.dto.PerplexityResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/competitors/{id}/perplexity-details")
public class CompetitorPerplexityResource {

    private final CompetitorService competitorService;
    private final PerplexityService perplexityService;
    private final ObjectMapper objectMapper;

    public CompetitorPerplexityResource(
        CompetitorService competitorService,
        PerplexityService perplexityService,
        ObjectMapper objectMapper
    ) {
        this.competitorService = competitorService;
        this.perplexityService = perplexityService;
        this.objectMapper = objectMapper;
    }

    @PostMapping
    public ResponseEntity<PerplexityResponse> refreshDetails(@PathVariable("id") Long id) {
        PerplexityRequest request = competitorService.preparePerplexityRequest(id);

        PerplexityResponse response = perplexityService.analyze(request);

        String json = objectMapper.writeValueAsString(response);

        competitorService.savePerplexityDetails(id, request, json);

        return ResponseEntity.ok(response);
    }

    @GetMapping
    public ResponseEntity<PerplexityResponse> getDetails(@PathVariable("id") Long id) {
        return competitorService
            .findPerplexityDetails(id)
            .map(json -> ResponseEntity.ok(objectMapper.readValue(json, PerplexityResponse.class)))
            .orElseGet(() -> ResponseEntity.noContent().build());
    }
}
