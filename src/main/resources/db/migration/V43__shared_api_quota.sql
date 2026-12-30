CREATE TABLE api_quota_window (
    singleton_id TINYINT PRIMARY KEY,
    window_minute BIGINT NOT NULL,
    clients INT NOT NULL,
    CONSTRAINT chk_api_quota_singleton CHECK (singleton_id = 1 AND clients >= 0)
);
INSERT INTO api_quota_window(singleton_id,window_minute,clients) VALUES (1,0,0);

CREATE TABLE api_quota_clients (
    window_minute BIGINT NOT NULL,
    client_tag BINARY(32) NOT NULL,
    accepted INT NOT NULL,
    PRIMARY KEY (window_minute,client_tag),
    CONSTRAINT chk_api_quota_accepted CHECK (accepted > 0)
);

-- Keep terminal retry sweeps on the failed-attempt range.
CREATE INDEX idx_notification_exhausted ON notification_outbox(status,attempts,lease_until,id);
