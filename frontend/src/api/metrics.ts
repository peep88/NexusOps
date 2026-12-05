import { request } from "./client";

export type MetricSample = {
  metricType: string;
  metricName: string;
  value: number;
  unit: string | null;
  labels: Record<string, unknown>;
  recordedAt: string;
};

export type MetricBucket = "1m" | "5m" | "15m" | "1h";

export type AggregatedMetricPoint = {
  metricType: string;
  metricName: string;
  unit: string | null;
  bucketStart: string;
  avg: number;
  min: number;
  max: number;
  sampleCount: number;
};

export type MetricQueryOptions = {
  limit?: number;
  metricName?: string;
  from?: string;
  to?: string;
};

export type AggregatedMetricQueryOptions = {
  from?: string;
  to?: string;
  bucket: MetricBucket;
  metricName?: string;
};

export async function fetchServerMetrics(
  serverId: string,
  accessToken: string,
  options?: MetricQueryOptions
): Promise<MetricSample[]> {
  const params = new URLSearchParams();
  if (options?.limit !== undefined) {
    params.set("limit", String(options.limit));
  }
  if (options?.metricName) {
    params.set("metricName", options.metricName);
  }
  if (options?.from) {
    params.set("from", options.from);
  }
  if (options?.to) {
    params.set("to", options.to);
  }
  const query = params.toString();
  const path = `/api/v1/servers/${encodeURIComponent(serverId)}/metrics${query ? `?${query}` : ""}`;
  return request(path, {
    headers: { Authorization: `Bearer ${accessToken}` }
  });
}

export async function fetchAggregatedMetrics(
  serverId: string,
  accessToken: string,
  options: AggregatedMetricQueryOptions
): Promise<AggregatedMetricPoint[]> {
  const params = new URLSearchParams({ bucket: options.bucket });
  if (options.from) {
    params.set("from", options.from);
  }
  if (options.to) {
    params.set("to", options.to);
  }
  if (options.metricName) {
    params.set("metricName", options.metricName);
  }
  return request(
    `/api/v1/servers/${encodeURIComponent(serverId)}/metrics/aggregated?${params.toString()}`,
    { headers: { Authorization: `Bearer ${accessToken}` } }
  );
}
