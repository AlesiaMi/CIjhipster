export type PerplexityEffort = 'fast' | 'low' | 'medium' | 'high';

export interface ApplicationSettings {
  perplexityPrompt: string;

  perplexityLiveEnabled: boolean;

  perplexityMaxNews: number;

  perplexitySearchDays: number;

  perplexityMaxTokens: number;

  perplexityEffort: PerplexityEffort;

  version: number;
}
