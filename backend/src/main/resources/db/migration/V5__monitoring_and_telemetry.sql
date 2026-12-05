ALTER TABLE servers
    ADD COLUMN collection_interval_seconds INTEGER NOT NULL DEFAULT 30,
    ADD CONSTRAINT servers_collection_interval_check
        CHECK (collection_interval_seconds BETWEEN 5 AND 3600);

CREATE INDEX metric_samples_server_name_time_idx
    ON metric_samples(server_id, metric_name, recorded_at DESC);

CREATE INDEX metric_samples_recorded_at_idx
    ON metric_samples(recorded_at);
