CREATE TABLE submissions (
    id BIGSERIAL PRIMARY KEY,
    source_code TEXT NOT NULL,
    language VARCHAR(50) NOT NULL,
    status VARCHAR(50) NOT NULL,
    stdout TEXT,
    stderr TEXT,
    execution_time_ms INT,
    memory_used_mb INT,
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);