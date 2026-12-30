-- Previews (package 2.6). A plan that was generated or copied from the shared cache is hidden until its owner accepts it.
-- It is a roadmap with preview set, which no roadmap endpoint shows, and its state is kept on the job that made it. A
-- preview that is rejected or expires is deleted, as nobody ever started it; the job stays for the accounts.
ALTER TABLE roadmaps ADD COLUMN preview boolean NOT NULL DEFAULT false;
ALTER TABLE roadmaps ADD CONSTRAINT roadmaps_preview_is_private
    CHECK (NOT preview OR (visibility = 'PRIVATE' AND deleted_at IS NULL));

-- A job that made no preview has none of the first four. The times are the database's.
ALTER TABLE generation_jobs ADD COLUMN plan_source varchar(16);
ALTER TABLE generation_jobs ADD COLUMN preview_state varchar(16);
ALTER TABLE generation_jobs ADD COLUMN preview_at timestamptz;
ALTER TABLE generation_jobs ADD COLUMN preview_expires_at timestamptz;
ALTER TABLE generation_jobs ADD COLUMN preview_decided_at timestamptz;
ALTER TABLE generation_jobs ADD COLUMN enrollment_id uuid;
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_plan_source_known
    CHECK (plan_source IN ('CACHED', 'GENERATED'));
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_preview_state_known
    CHECK (preview_state IN ('OPEN', 'ACCEPTED', 'REJECTED', 'EXPIRED'));
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_preview_is_whole CHECK (
    (preview_state IS NULL) = (plan_source IS NULL) AND (preview_state IS NULL) = (preview_at IS NULL)
    AND (preview_state IS NULL) = (preview_expires_at IS NULL));
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_preview_of_success
    CHECK (preview_state IS NULL OR status = 'SUCCEEDED');
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_preview_decided CHECK (
    (preview_decided_at IS NOT NULL) = (preview_state IS NOT NULL AND preview_state <> 'OPEN'));
-- The plan is there exactly until it is rejected or expires.
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_preview_has_plan CHECK (
    preview_state IS NULL OR (result_version_id IS NULL) = (preview_state IN ('REJECTED', 'EXPIRED')));
-- What accepting the preview started, once.
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_enrollment_fk
    FOREIGN KEY (enrollment_id) REFERENCES enrollments (id);
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_enrollment_key UNIQUE (enrollment_id);
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_enrollment_when_accepted CHECK (
    (enrollment_id IS NOT NULL) = (preview_state IS NOT NULL AND preview_state = 'ACCEPTED'));

-- A plan from the shared cache costs nobody anything, so its job, which is written finished, takes no allowance either.
ALTER TABLE generation_jobs DROP CONSTRAINT generation_jobs_allowance_unless_own;
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_allowance_unless_own_or_cached
    CHECK ((key_source = 'OWN' OR plan_source IS NOT DISTINCT FROM 'CACHED') = (allowance_id IS NULL));
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_cached_without_attempts
    CHECK (plan_source IS DISTINCT FROM 'CACHED' OR attempts = 0);

-- What the clean-up looks for, and what deleting a preview's roadmap makes the database look for.
CREATE INDEX generation_jobs_preview_idx ON generation_jobs (preview_expires_at) WHERE preview_state = 'OPEN';
CREATE INDEX generation_jobs_result_idx ON generation_jobs (result_version_id) WHERE result_version_id IS NOT NULL;
CREATE INDEX enrollments_version_idx ON enrollments (roadmap_id, version_id);
CREATE INDEX roadmaps_forked_from_idx ON roadmaps (forked_from_roadmap_id) WHERE forked_from_roadmap_id IS NOT NULL;

ALTER TABLE enrollments DROP CONSTRAINT enrollments_plan_source_known;
ALTER TABLE enrollments ADD CONSTRAINT enrollments_plan_source_known
    CHECK (plan_source IN ('CURATED', 'MANUAL', 'CACHED', 'GENERATED'));
-- The approved words that a plan about health was accepted with. They stay on the quest, whatever policy comes after.
ALTER TABLE enrollments ADD COLUMN health_notice varchar(600);
