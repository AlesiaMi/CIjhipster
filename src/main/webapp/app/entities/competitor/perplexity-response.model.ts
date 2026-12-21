export interface IPerplexityResponse {
  competitorName: string;
  generatedAt: string;
  mock: boolean;
  summary: string;
  latestUpdates: IPerplexityUpdate[];
  sources: IPerplexitySource[];
  markdown: string;
}

export interface IPerplexityUpdate {
  title: string;
  description: string;
  publishedAt: string | null;
  sourceIndexes: number[];
}

export interface IPerplexitySource {
  title: string;
  url: string;
}

export type DraftMode = 'SAVED' | 'MOCK' | 'LIVE';

export interface IPerplexityDraft {
  draftId: string;
  competitorId: number;
  report: IPerplexityResponse;
  messages: { role: 'user' | 'assistant'; content: string; createdAt: string }[];
  updatedAt: string;
}
