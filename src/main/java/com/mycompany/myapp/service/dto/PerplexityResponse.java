package com.mycompany.myapp.service.dto;

import java.util.List;

public record PerplexityResponse(
    String competitorName,
    String generatedAt,
    boolean mock,
    String summary,
    List<Update> latestUpdates,
    List<Source> sources,
    String markdown
) {
    public record Update(String title, String description, String publishedAt, List<Integer> sourceIndexes) {}

    public record Source(String title, String url) {}
}
