-- One fixed window per rate-limit bucket, shared by every backend instance. Expired rows are removed by the limiter.
CREATE TABLE rate_limit_counters (
    id             uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    bucket         varchar(128) NOT NULL,
    requests       integer      NOT NULL,
    window_ends_at timestamptz  NOT NULL,
    created_at     timestamptz  NOT NULL DEFAULT now(),
    updated_at     timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT rate_limit_counters_bucket_key UNIQUE (bucket),
    CONSTRAINT rate_limit_counters_requests_positive CHECK (requests > 0)
);

CREATE INDEX rate_limit_counters_window_ends_at ON rate_limit_counters (window_ends_at);
