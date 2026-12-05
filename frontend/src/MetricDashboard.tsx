import { useEffect, useState } from "react";
import {
  AggregatedMetricPoint,
  fetchAggregatedMetrics,
  fetchServerMetrics,
  MetricBucket,
  MetricSample
} from "./api/metrics";

type TimeRangeKey = "latest" | "1h" | "6h" | "24h" | "7d";

type TimeRangeOption = {
  key: TimeRangeKey;
  label: string;
  bucket?: MetricBucket;
  durationMs?: number;
};

const TIME_RANGES: TimeRangeOption[] = [
  { key: "latest", label: "Latest" },
  { key: "1h", label: "1h (1m)", bucket: "1m", durationMs: 60 * 60 * 1000 },
  { key: "6h", label: "6h (5m)", bucket: "5m", durationMs: 6 * 60 * 60 * 1000 },
  { key: "24h", label: "24h (15m)", bucket: "15m", durationMs: 24 * 60 * 60 * 1000 },
  { key: "7d", label: "7d (1h)", bucket: "1h", durationMs: 7 * 24 * 60 * 60 * 1000 }
];

type MetricKind = "percent" | "bytes" | "count" | "rate";

type MetricDefinition = {
  name: string;
  label: string;
  kind: MetricKind;
};

const DASHBOARD_METRICS: MetricDefinition[] = [
  { name: "cpu.usage_percent", label: "CPU usage", kind: "percent" },
  { name: "memory.usage_percent", label: "Memory usage", kind: "percent" },
  { name: "disk.usage_percent", label: "Disk usage", kind: "percent" },
  { name: "memory.used_bytes", label: "Memory used", kind: "bytes" },
  { name: "disk.used_bytes", label: "Disk used", kind: "bytes" },
  { name: "process.count", label: "Processes", kind: "count" },
  { name: "network.received_bytes", label: "Network Rx", kind: "rate" },
  { name: "network.sent_bytes", label: "Network Tx", kind: "rate" }
];

type ChartPoint = {
  timestamp: string;
  value: number;
  min?: number;
  max?: number;
  sampleCount?: number;
};

type Props = {
  serverId: string;
  accessToken: string;
};

function formatBytes(value: number, suffix = ""): string {
  if (!Number.isFinite(value) || value < 0) {
    return "—";
  }
  const units = ["B", "KB", "MB", "GB", "TB"];
  let scaled = value;
  let index = 0;
  while (scaled >= 1024 && index < units.length - 1) {
    scaled /= 1024;
    index++;
  }
  const digits = index === 0 ? 0 : 1;
  return `${scaled.toFixed(digits)} ${units[index]}${suffix}`;
}

export function formatMetricValue(value: number, kind: MetricKind): string {
  switch (kind) {
    case "percent":
      return `${value.toFixed(1)}%`;
    case "bytes":
      return formatBytes(value);
    case "rate":
      return formatBytes(value, "/s");
    case "count":
      return Math.round(value).toLocaleString();
  }
}

function buildSeries(
  metricName: string,
  kind: MetricKind,
  rawSamples: MetricSample[],
  aggregatedPoints: AggregatedMetricPoint[],
  isAggregated: boolean
): ChartPoint[] {
  const source: ChartPoint[] = isAggregated
    ? aggregatedPoints
        .filter((point) => point.metricName === metricName)
        .map((point) => ({
          timestamp: point.bucketStart,
          value: point.avg,
          min: point.min,
          max: point.max,
          sampleCount: point.sampleCount
        }))
    : rawSamples
        .filter((sample) => sample.metricName === metricName)
        .slice(-60)
        .map((sample) => ({
          timestamp: sample.recordedAt,
          value: sample.value
        }));

  if (kind !== "rate") {
    return source;
  }

  const rates: ChartPoint[] = [];
  for (let i = 1; i < source.length; i++) {
    const prev = source[i - 1];
    const curr = source[i];
    const elapsedSeconds = (Date.parse(curr.timestamp) - Date.parse(prev.timestamp)) / 1000;
    const delta = curr.value - prev.value;
    if (elapsedSeconds > 0 && delta >= 0) {
      rates.push({
        timestamp: curr.timestamp,
        value: delta / elapsedSeconds,
        sampleCount: curr.sampleCount
      });
    }
  }
  return rates;
}

function MetricCard({
  label,
  kind,
  points
}: {
  label: string;
  kind: MetricKind;
  points: ChartPoint[];
}) {
  const [hoverIndex, setHoverIndex] = useState<number | null>(null);

  const values = points.map((p) => p.value);
  const latest = points[points.length - 1];
  const activePoint =
    hoverIndex !== null && hoverIndex >= 0 && hoverIndex < points.length
      ? points[hoverIndex]
      : null;

  const minVal = values.length > 0 ? Math.min(...values) : 0;
  const maxVal = values.length > 0 ? Math.max(...values) : 0;
  const avgVal = values.length > 0 ? values.reduce((a, b) => a + b, 0) / values.length : 0;

  const domainMin = kind === "percent" ? 0 : Math.min(0, minVal);
  const domainMax =
    kind === "percent" ? 100 : maxVal > domainMin ? maxVal * 1.1 : domainMin + 1;
  const span = domainMax - domainMin || 1;

  const toY = (val: number) => {
    const clamped = Math.max(domainMin, Math.min(domainMax, val));
    return 100 - ((clamped - domainMin) / span) * 100;
  };

  const coordinates = points
    .map((point, index) => {
      const x = points.length === 1 ? 50 : (index * 100) / (points.length - 1);
      return `${x},${toY(point.value)}`;
    })
    .join(" ");

  const bandPoints =
    points.length > 1 && points.every((p) => p.min !== undefined && p.max !== undefined)
      ? [
          ...points.map((p, i) => `${(i * 100) / (points.length - 1)},${toY(p.max!)}`),
          ...[...points]
            .reverse()
            .map((p, i) => `${((points.length - 1 - i) * 100) / (points.length - 1)},${toY(p.min!)}`)
        ].join(" ")
      : null;

  return (
    <article className="metric-card">
      <div className="metric-card-heading">
        <h3>{label}</h3>
        <strong>{latest ? formatMetricValue(latest.value, kind) : "—"}</strong>
      </div>
      {points.length > 0 ? (
        <>
          <svg
            className="metric-chart"
            viewBox="0 0 100 100"
            role="img"
            aria-label={`${label} trend`}
            preserveAspectRatio="none"
            onMouseLeave={() => setHoverIndex(null)}
            onMouseMove={(event) => {
              const rect = event.currentTarget.getBoundingClientRect();
              if (rect.width <= 0 || points.length === 0) return;
              const ratio = Math.max(0, Math.min(1, (event.clientX - rect.left) / rect.width));
              setHoverIndex(Math.round(ratio * (points.length - 1)));
            }}
          >
            {bandPoints ? <polygon className="metric-band" points={bandPoints} /> : null}
            <polyline points={coordinates} />
            {activePoint && hoverIndex !== null ? (
              <circle
                className="metric-hover-dot"
                cx={points.length === 1 ? 50 : (hoverIndex * 100) / (points.length - 1)}
                cy={toY(activePoint.value)}
                r="2.5"
              />
            ) : null}
          </svg>
          <p className="metric-stats">
            min {formatMetricValue(minVal, kind)} · avg {formatMetricValue(avgVal, kind)} · max{" "}
            {formatMetricValue(maxVal, kind)}
          </p>
          <p>
            {activePoint ? (
              <>
                {new Date(activePoint.timestamp).toLocaleString()}:{" "}
                <strong>{formatMetricValue(activePoint.value, kind)}</strong>
                {activePoint.sampleCount !== undefined ? ` (${activePoint.sampleCount} samples)` : ""}
              </>
            ) : (
              <>
                {points.length} points · latest {new Date(latest.timestamp).toLocaleTimeString()}
              </>
            )}
          </p>
        </>
      ) : (
        <p>No {label.toLowerCase()} samples yet.</p>
      )}
    </article>
  );
}

export function MetricDashboard({ serverId, accessToken }: Props) {
  const [range, setRange] = useState<TimeRangeKey>("latest");
  const [rawSamples, setRawSamples] = useState<MetricSample[]>([]);
  const [aggregated, setAggregated] = useState<AggregatedMetricPoint[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [refreshCounter, setRefreshCounter] = useState(0);

  const selectedOption = TIME_RANGES.find((item) => item.key === range) ?? TIME_RANGES[0];
  const isAggregated = Boolean(selectedOption.bucket);

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError(null);

    const load = async () => {
      try {
        if (selectedOption.bucket && selectedOption.durationMs) {
          const to = new Date();
          const from = new Date(to.getTime() - selectedOption.durationMs);
          const data = await fetchAggregatedMetrics(serverId, accessToken, {
            from: from.toISOString(),
            to: to.toISOString(),
            bucket: selectedOption.bucket
          });
          if (active) {
            setAggregated(data);
            setRawSamples([]);
          }
        } else {
          const data = await fetchServerMetrics(serverId, accessToken);
          if (active) {
            setRawSamples(data);
            setAggregated([]);
          }
        }
      } catch (reason: unknown) {
        if (active) {
          setError(reason instanceof Error ? reason.message : "Unable to load metrics");
        }
      } finally {
        if (active) {
          setLoading(false);
        }
      }
    };

    load();
    return () => {
      active = false;
    };
  }, [serverId, accessToken, range, refreshCounter]);

  const recentSamples = rawSamples.slice(-16).reverse();

  return (
    <section className="metric-dashboard" aria-label="Server metrics">
      <div className="dashboard-toolbar">
        <h3>Telemetry ({selectedOption.label})</h3>
        <div className="range-controls" role="group" aria-label="Metric time range">
          {TIME_RANGES.map((option) => (
            <button
              key={option.key}
              type="button"
              className={option.key === range ? "range-button active" : "secondary-button range-button"}
              aria-pressed={option.key === range}
              onClick={() => setRange(option.key)}
            >
              {option.label}
            </button>
          ))}
          <button
            type="button"
            className="secondary-button range-button"
            disabled={loading}
            onClick={() => setRefreshCounter((c) => c + 1)}
          >
            Refresh
          </button>
        </div>
      </div>

      {loading ? <p>Loading metric data…</p> : null}
      {error ? <p className="error">{error}</p> : null}

      {!loading && !error ? (
        <>
          <div className="metric-charts">
            {DASHBOARD_METRICS.map((metric) => (
              <MetricCard
                key={metric.name}
                label={metric.label}
                kind={metric.kind}
                points={buildSeries(metric.name, metric.kind, rawSamples, aggregated, isAggregated)}
              />
            ))}
          </div>

          {!isAggregated ? (
            <>
              <h3>Latest samples</h3>
              {recentSamples.length > 0 ? (
                <div className="metric-table-wrap">
                  <table className="metric-table">
                    <thead>
                      <tr>
                        <th>Metric</th>
                        <th>Value</th>
                        <th>Recorded</th>
                      </tr>
                    </thead>
                    <tbody>
                      {recentSamples.map((sample, index) => (
                        <tr key={`${sample.metricName}-${sample.recordedAt}-${index}`}>
                          <td>{sample.metricName}</td>
                          <td>
                            {sample.value.toLocaleString()} {sample.unit ?? ""}
                          </td>
                          <td>{new Date(sample.recordedAt).toLocaleString()}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              ) : (
                <p>No metric samples have been received for this server.</p>
              )}
            </>
          ) : null}
        </>
      ) : null}
    </section>
  );
}
