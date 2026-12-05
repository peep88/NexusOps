package com.nexusops.metrics;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
public class MetricRepository {
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public MetricRepository(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    public void insertBatch(UUID serverId, java.util.List<MetricSample> samples) {
        jdbcTemplate.batchUpdate("""
                INSERT INTO metric_samples
                    (server_id, metric_type, metric_name, value, unit, labels, recorded_at)
                VALUES (?, ?, ?, ?, ?, ?::jsonb, ?)
                """, samples, samples.size(), (ps, sample) -> {
            ps.setObject(1, serverId);
            ps.setString(2, sample.metricType());
            ps.setString(3, sample.metricName());
            ps.setBigDecimal(4, sample.value());
            ps.setString(5, sample.unit());
            try {
                ps.setString(6, objectMapper.writeValueAsString(sample.labels()));
            } catch (JsonProcessingException exception) {
                throw new IllegalArgumentException("Metric labels must be valid JSON", exception);
            }
            Instant recordedAt = sample.recordedAt();
            ps.setTimestamp(7, Timestamp.from(recordedAt == null ? Instant.now() : recordedAt));
        });
    }

    public List<MetricSample> findLatestForServer(UUID serverId, int limit) {
        return jdbcTemplate.query("""
            SELECT metric_type, metric_name, value, unit, labels_json, recorded_at
            FROM (
                SELECT metric_type, metric_name, value, unit, labels::text AS labels_json, recorded_at, id
                FROM metric_samples
                WHERE server_id = ?
                ORDER BY recorded_at DESC, id DESC
                LIMIT ?
            ) recent
            ORDER BY recorded_at ASC, id ASC
            """, this::mapSample, serverId, limit);
    }

    public List<MetricSample> findForServer(
            UUID serverId,
            String metricName,
            Instant from,
            Instant to,
            int limit
    ) {
        StringBuilder sql = new StringBuilder("""
                SELECT metric_type, metric_name, value, unit, labels_json, recorded_at
                FROM (
                    SELECT metric_type, metric_name, value, unit, labels::text AS labels_json, recorded_at, id
                    FROM metric_samples
                    WHERE server_id = ?
                """);
        List<Object> params = new ArrayList<>();
        params.add(serverId);
        if (metricName != null && !metricName.isBlank()) {
            sql.append(" AND metric_name = ?\n");
            params.add(metricName.trim());
        }
        if (from != null) {
            sql.append(" AND recorded_at >= ?\n");
            params.add(Timestamp.from(from));
        }
        if (to != null) {
            sql.append(" AND recorded_at <= ?\n");
            params.add(Timestamp.from(to));
        }
        sql.append("""
                    ORDER BY recorded_at DESC, id DESC
                    LIMIT ?
                ) recent
                ORDER BY recorded_at ASC, id ASC
                """);
        params.add(limit);
        return jdbcTemplate.query(sql.toString(), this::mapSample, params.toArray());
    }

    public List<AggregatedMetricPoint> aggregateForServer(
            UUID serverId,
            String metricName,
            Instant from,
            Instant to,
            String postgresInterval
    ) {
        StringBuilder sql = new StringBuilder("""
                SELECT metric_type,
                       metric_name,
                       MAX(unit) AS unit,
                       date_bin(?::interval, recorded_at, TIMESTAMPTZ '2020-01-01T00:00:00Z') AS bucket_start,
                       ROUND(AVG(value), 4) AS avg_value,
                       MIN(value) AS min_value,
                       MAX(value) AS max_value,
                       COUNT(*) AS sample_count
                FROM metric_samples
                WHERE server_id = ?
                  AND recorded_at >= ?
                  AND recorded_at <= ?
                """);
        List<Object> params = new ArrayList<>();
        params.add(postgresInterval);
        params.add(serverId);
        params.add(Timestamp.from(from));
        params.add(Timestamp.from(to));
        if (metricName != null && !metricName.isBlank()) {
            sql.append(" AND metric_name = ?\n");
            params.add(metricName.trim());
        }
        sql.append("""
                GROUP BY metric_type, metric_name, bucket_start
                ORDER BY bucket_start ASC, metric_name ASC
                """);
        return jdbcTemplate.query(sql.toString(), (rs, rowNum) -> {
            OffsetDateTime bucketStart = rs.getObject("bucket_start", OffsetDateTime.class);
            return new AggregatedMetricPoint(
                    rs.getString("metric_type"),
                    rs.getString("metric_name"),
                    rs.getString("unit"),
                    bucketStart.toInstant(),
                    rs.getBigDecimal("avg_value"),
                    rs.getBigDecimal("min_value"),
                    rs.getBigDecimal("max_value"),
                    rs.getLong("sample_count")
            );
        }, params.toArray());
    }

    public int deleteOlderThan(Instant cutoff, int batchSize) {
        return jdbcTemplate.update("""
                DELETE FROM metric_samples
                WHERE id IN (
                    SELECT id
                    FROM metric_samples
                    WHERE recorded_at < ?
                    ORDER BY recorded_at ASC
                    LIMIT ?
                )
                """, Timestamp.from(cutoff), batchSize);
    }

    private MetricSample mapSample(ResultSet rs, int rowNum) throws SQLException {
        Map<String, Object> labels;
        try {
            labels = objectMapper.readValue(
                    rs.getString("labels_json"), new TypeReference<Map<String, Object>>() {}
            );
        } catch (JsonProcessingException exception) {
            throw new SQLException("Stored metric labels are invalid JSON", exception);
        }
        return new MetricSample(
                rs.getString("metric_type"),
                rs.getString("metric_name"),
                rs.getBigDecimal("value"),
                rs.getString("unit"),
                labels,
                rs.getTimestamp("recorded_at").toInstant()
        );
    }
}
