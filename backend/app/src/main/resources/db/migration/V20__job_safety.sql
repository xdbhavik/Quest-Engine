-- What the safety review made of a job (task 2.5.4). health_related is set as soon as anything about the job is found to be
-- about health, and never taken back: a later attempt that finds nothing does not undo it. For a saved plan there are also
-- the version of the policy and checks that allowed it, for a preview that is accepted later (2.6), and the approved words
-- that a health plan must always be shown with, whatever policy comes after. Why a job was refused is in error_details,
-- as codes; those words come from the policy when the job is read.
ALTER TABLE generation_jobs ADD COLUMN safety_version varchar(100);
ALTER TABLE generation_jobs ADD COLUMN health_related boolean NOT NULL DEFAULT false;
ALTER TABLE generation_jobs ADD COLUMN health_notice varchar(600);
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_safety_version_of_success
    CHECK (safety_version IS NULL OR status = 'SUCCEEDED');
-- Exactly the health plans have a notice, so none is saved without it, nor as if it were not about health.
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_health_plan_has_notice
    CHECK ((health_notice IS NOT NULL) = (health_related AND status = 'SUCCEEDED'));
