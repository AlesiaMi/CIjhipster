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
