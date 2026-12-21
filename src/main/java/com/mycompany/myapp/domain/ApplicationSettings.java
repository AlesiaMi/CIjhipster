package com.mycompany.myapp.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "application_settings", schema = "public")
public class ApplicationSettings {

    @Id
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "perplexity_prompt", nullable = false, columnDefinition = "text")
    private String perplexityPrompt;

    @Column(name = "perplexity_live_enabled", nullable = false)
    private boolean perplexityLiveEnabled;

    @Column(name = "perplexity_max_news", nullable = false)
    private int perplexityMaxNews;

    @Column(name = "perplexity_search_days", nullable = false)
    private int perplexitySearchDays;

    @Column(name = "perplexity_max_tokens", nullable = false)
    private int perplexityMaxTokens;

    @Column(name = "perplexity_effort", nullable = false, length = 30)
    private String perplexityEffort;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public Long getId() {
        return id;
    }

    public String getPerplexityPrompt() {
        return perplexityPrompt;
    }

    public void setPerplexityPrompt(String perplexityPrompt) {
        this.perplexityPrompt = perplexityPrompt;
    }

    public boolean isPerplexityLiveEnabled() {
        return perplexityLiveEnabled;
    }

    public void setPerplexityLiveEnabled(boolean perplexityLiveEnabled) {
        this.perplexityLiveEnabled = perplexityLiveEnabled;
    }

    public int getPerplexityMaxNews() {
        return perplexityMaxNews;
    }

    public void setPerplexityMaxNews(int perplexityMaxNews) {
        this.perplexityMaxNews = perplexityMaxNews;
    }

    public int getPerplexitySearchDays() {
        return perplexitySearchDays;
    }

    public void setPerplexitySearchDays(int perplexitySearchDays) {
        this.perplexitySearchDays = perplexitySearchDays;
    }

    public int getPerplexityMaxTokens() {
        return perplexityMaxTokens;
    }

    public void setPerplexityMaxTokens(int perplexityMaxTokens) {
        this.perplexityMaxTokens = perplexityMaxTokens;
    }

    public String getPerplexityEffort() {
        return perplexityEffort;
    }

    public void setPerplexityEffort(String perplexityEffort) {
        this.perplexityEffort = perplexityEffort;
    }

    public Long getVersion() {
        return version;
    }
}
