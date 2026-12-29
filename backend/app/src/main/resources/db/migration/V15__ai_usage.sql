-- One row for each attempt at a planning job (task 2.3.3, conflict C17), written when the attempt is claimed, so that a
-- worker that is killed leaves its row. It starts with the most the attempt may cost. The tokens really used replace
-- that when they are reported; until then the cost is marked as estimated. Neither a job nor a user can be deleted
-- while its rows are here: account deletion (4.7.4) handles them.
CREATE TABLE ai_usage (
    id         uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    uuid          NOT NULL,
    job_id     uuid          NOT NULL,
    model      varchar(100)  NOT NULL,
    attempt    integer       NOT NULL,
    tokens_in  integer,
    tokens_out integer,
    -- US dollars.
    cost       numeric(14,6) NOT NULL,
    estimated  boolean       NOT NULL DEFAULT true,
    outcome    varchar(16)   NOT NULL DEFAULT 'RUNNING',
    ended_at   timestamptz,
    created_at timestamptz   NOT NULL DEFAULT now(),
    updated_at timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT ai_usage_user_fk FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT ai_usage_job_fk FOREIGN KEY (job_id) REFERENCES generation_jobs (id),
    CONSTRAINT ai_usage_attempt_key UNIQUE (job_id, attempt),
    CONSTRAINT ai_usage_attempt_positive CHECK (attempt >= 1),
    CONSTRAINT ai_usage_tokens_not_negative CHECK (tokens_in >= 0 AND tokens_out >= 0),
    CONSTRAINT ai_usage_tokens_together CHECK ((tokens_in IS NULL) = (tokens_out IS NULL)),
    CONSTRAINT ai_usage_cost_not_negative CHECK (cost >= 0),
    CONSTRAINT ai_usage_exact_has_tokens CHECK (estimated OR tokens_in IS NOT NULL),
    CONSTRAINT ai_usage_outcome_known CHECK (
        outcome IN ('RUNNING', 'SUCCEEDED', 'FAILED', 'TIMED_OUT', 'LEASE_EXPIRED', 'INTERRUPTED')),
    CONSTRAINT ai_usage_ended_unless_running CHECK ((outcome = 'RUNNING') = (ended_at IS NULL))
);
CREATE INDEX ai_usage_user_idx ON ai_usage (user_id);
-- What was spent in a day.
CREATE INDEX ai_usage_created_idx ON ai_usage (created_at);

-- The most one attempt at the job may cost, in US dollars. Set when the job is created, and raised at a claim if limits or
-- prices have gone up since. As in V14 there are no jobs to
-- fill in, and if there are any this stops with nothing changed.
ALTER TABLE generation_jobs ADD COLUMN attempt_cost_max numeric(14,6) NOT NULL;
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_attempt_cost_not_negative CHECK (attempt_cost_max >= 0);
