import { afterEach, describe, expect, it, vi } from "vitest";
import { fetchAggregatedMetrics, fetchServerMetrics } from "./metrics";

describe("metrics API", () => {
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it("requests a server's recent samples with the access token", async () => {
    const samples = [{
      metricType: "cpu",
      metricName: "cpu.usage_percent",
      value: 42.5,
      unit: "percent",
      labels: {},
      recordedAt: "2026-11-28T11:00:00Z"
    }];
    const fetchMock = vi.fn().mockResolvedValue(
      new Response(JSON.stringify({
        data: samples,
        meta: { requestId: "request-1" },
        error: null
      }), { status: 200 })
    );
    vi.stubGlobal("fetch", fetchMock);

    await expect(fetchServerMetrics("server-1", "access-token")).resolves.toEqual(samples);
    expect(fetchMock).toHaveBeenCalledWith(
      "/api/v1/servers/server-1/metrics",
      expect.objectContaining({
        headers: expect.objectContaining({ Authorization: "Bearer access-token" })
      })
    );
  });

  it("requests filtered and aggregated metrics with query parameters", async () => {
    const aggregated = [{
      metricType: "cpu",
      metricName: "cpu.usage_percent",
      unit: "percent",
      bucketStart: "2026-12-05T11:00:00Z",
      avg: 30,
      min: 20,
      max: 40,
      sampleCount: 4
    }];
    const fetchMock = vi.fn().mockResolvedValue(
      new Response(JSON.stringify({
        data: aggregated,
        meta: { requestId: "request-2" },
        error: null
      }), { status: 200 })
    );
    vi.stubGlobal("fetch", fetchMock);

    await expect(
      fetchAggregatedMetrics("server-1", "access-token", {
        from: "2026-12-05T10:00:00Z",
        to: "2026-12-05T11:00:00Z",
        bucket: "5m",
        metricName: "cpu.usage_percent"
      })
    ).resolves.toEqual(aggregated);

    expect(fetchMock).toHaveBeenCalledWith(
      "/api/v1/servers/server-1/metrics/aggregated?bucket=5m&from=2026-12-05T10%3A00%3A00Z&to=2026-12-05T11%3A00%3A00Z&metricName=cpu.usage_percent",
      expect.objectContaining({
        headers: expect.objectContaining({ Authorization: "Bearer access-token" })
      })
    );
  });
});
