-- How many planning jobs a user has paid for in one UTC calendar month with one model (tasks 2.3.1 and 2.3.2). A new
-- month is a new row, so nothing is reset. The limit is a setting. Deleting a user does not cascade here: account
-- deletion (4.7.4) handles it.
CREATE TABLE ai_allowances (
    id           uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id      uuid         NOT NULL,
    model        varchar(100) NOT NULL,
    period_start date         NOT NULL,
    -- Jobs that are queued or running, and jobs that succeeded.
    reserved     integer      NOT NULL DEFAULT 0,
    used         integer      NOT NULL DEFAULT 0,
    created_at   timestamptz  NOT NULL DEFAULT now(),
    updated_at   timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT ai_allowances_user_fk FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT ai_allowances_period_key UNIQUE (user_id, model, period_start),
    CONSTRAINT ai_allowances_period_is_a_month CHECK (extract(day FROM period_start) = 1),
    CONSTRAINT ai_allowances_reserved_not_negative CHECK (reserved >= 0),
    CONSTRAINT ai_allowances_used_not_negative CHECK (used >= 0)
);

-- The model a job uses, and the allowance its unit was reserved from, which is where it is settled even if the month
-- has changed since. Nothing could create a job in production before this, so there are none to fill in. If there are
-- any after all, this stops with nothing changed.
ALTER TABLE generation_jobs ADD COLUMN model varchar(100) NOT NULL;
ALTER TABLE generation_jobs ADD COLUMN allowance_id uuid NOT NULL;
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_allowance_fk
    FOREIGN KEY (allowance_id) REFERENCES ai_allowances (id);
CREATE INDEX generation_jobs_allowance_idx ON generation_jobs (allowance_id);
