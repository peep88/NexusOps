import { act } from "react";
import { createRoot, Root } from "react-dom/client";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { MetricDashboard } from "./MetricDashboard";

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

function apiOk(data: unknown) {
  return new Response(
    JSON.stringify({ data, meta: { requestId: "req-1" }, error: null }),
    { status: 200 }
  );
}

describe("MetricDashboard", () => {
  let container: HTMLDivElement;
  let root: Root;

  beforeEach(() => {
    container = document.createElement("div");
    document.body.appendChild(container);
    root = createRoot(container);
  });

  afterEach(async () => {
    await act(async () => {
      root.unmount();
    });
    container.remove();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it("renders all 8 telemetry cards, computes network rates, and switches to aggregated ranges", async () => {
    const rawSamples = [
      {
        metricType: "cpu",
        metricName: "cpu.usage_percent",
        value: 25.5,
        unit: "percent",
        labels: {},
        recordedAt: "2026-12-05T10:00:00Z"
      },
      {
        metricType: "network",
        metricName: "network.received_bytes",
        value: 1000,
        unit: "bytes",
        labels: {},
        recordedAt: "2026-12-05T10:00:00Z"
      },
      {
        metricType: "network",
        metricName: "network.received_bytes",
        value: 3048,
        unit: "bytes",
        labels: {},
        recordedAt: "2026-12-05T10:00:02Z"
      }
    ];

    const aggregatedPoints = [
      {
        metricType: "cpu",
        metricName: "cpu.usage_percent",
        unit: "percent",
        bucketStart: "2026-12-05T10:00:00Z",
        avg: 41.2,
        min: 30,
        max: 55,
        sampleCount: 4
      }
    ];

    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(apiOk(rawSamples))
      .mockResolvedValueOnce(apiOk(aggregatedPoints));
    vi.stubGlobal("fetch", fetchMock);

    await act(async () => {
      root.render(<MetricDashboard serverId="srv-1" accessToken="jwt-token" />);
    });

    expect(container.textContent).toContain("CPU usage");
    expect(container.textContent).toContain("25.5%");
    expect(container.textContent).toContain("Network Rx");
    expect(container.textContent).toContain("1.0 KB/s");
    expect(container.textContent).toContain("Latest samples");

    const oneHourButton = Array.from(container.querySelectorAll("button")).find(
      (btn) => btn.textContent === "1h (1m)"
    );
    expect(oneHourButton).toBeTruthy();

    await act(async () => {
      oneHourButton!.click();
    });

    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(String(fetchMock.mock.calls[1][0])).toContain("/api/v1/servers/srv-1/metrics/aggregated?bucket=1m");
    expect(container.textContent).toContain("41.2%");
    expect(container.textContent).not.toContain("Latest samples");
  });
});
