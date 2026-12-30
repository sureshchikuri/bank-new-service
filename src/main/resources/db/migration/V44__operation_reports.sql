-- One latest report per random process identifier. Times are UTC epoch seconds.
CREATE TABLE operation_reports (
    instance_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    sampled_at BIGINT NOT NULL,
    stale_after INT NOT NULL,
    transitions BIGINT NOT NULL,
    signals VARCHAR(255) CHARACTER SET ascii NOT NULL,
    INDEX idx_operation_reports_age (sampled_at, instance_id),
    CONSTRAINT chk_operation_report_bounds CHECK (
        sampled_at >= 0 AND stale_after BETWEEN 5 AND 10800 AND transitions >= 0
    )
);
