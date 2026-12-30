-- What became of each plan, for comparing curated, cached and generated ones (task 2.6.5). It holds IDs and times only.
-- first_completed_at is when the first node was completed. It comes from the XP ledger, which keeps the first time a node
-- was completed whatever happens to the node afterwards. A plan from the catalog is started without a job, so it has
-- neither a submission nor a preview.
CREATE VIEW plan_outcomes AS
    SELECT j.plan_source AS source, j.id AS job_id, j.enrollment_id, j.created_at AS submitted_at, j.preview_at,
           CASE WHEN j.preview_state = 'ACCEPTED' THEN j.preview_decided_at END AS accepted_at,
           (SELECT min(x.created_at) FROM xp_ledger x WHERE x.enrollment_id = j.enrollment_id AND x.reason = 'NODE')
               AS first_completed_at
    FROM generation_jobs j
    WHERE j.plan_source IS NOT NULL
    UNION ALL
    SELECT e.plan_source, NULL, e.id, NULL, NULL, e.started_at,
           (SELECT min(x.created_at) FROM xp_ledger x WHERE x.enrollment_id = e.id AND x.reason = 'NODE')
    FROM enrollments e
    WHERE e.plan_source = 'CURATED';
