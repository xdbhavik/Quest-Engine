-- What was wrong with the last draft, for the next attempt at the same job (task 2.4.4). The error columns say how a job
-- ended, so they stay empty while it can still succeed. It holds codes, positions and limits, never text of a draft or
-- of the user, and is not returned by the API.
ALTER TABLE generation_jobs ADD COLUMN retry_errors jsonb;
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_retry_errors_while_open
    CHECK (retry_errors IS NULL OR status IN ('QUEUED', 'RUNNING'));
