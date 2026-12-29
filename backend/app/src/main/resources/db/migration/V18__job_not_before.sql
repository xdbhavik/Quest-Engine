-- When a job that waits for its next attempt may be claimed again, after a busy or failing provider (task 2.4.4). It
-- never leaves too little time before the deadline. A waiting job is a queued one in every other way: it keeps its allowance, counts towards
-- the spend limit and is timed out. Null is at once.
ALTER TABLE generation_jobs ADD COLUMN not_before timestamptz;
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_not_before_while_queued
    CHECK (not_before IS NULL OR status = 'QUEUED');
