CREATE TABLE c0r_proxy_requests (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    created_at_ms INTEGER NOT NULL
);

CREATE INDEX c0r_proxy_requests_created_at_ms_idx
    ON c0r_proxy_requests(created_at_ms);
