-- What the safety review made of a job's plan (task 2.5.4). The version of the policy and checks that the plan was allowed
-- under, for a preview that is accepted later (2.6), and whether the plan is about health and so is shown with the advice
-- to consult a professional. Both stay empty for a job that saved no plan. Why a job was refused is in error_details, as
-- codes; the words for the user come from the policy when the job is read.
ALTER TABLE generation_jobs ADD COLUMN safety_version varchar(100);
ALTER TABLE generation_jobs ADD COLUMN health_related boolean NOT NULL DEFAULT false;
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_safety_version_of_success
    CHECK (safety_version IS NULL OR status = 'SUCCEEDED');
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_health_was_reviewed
    CHECK (NOT health_related OR safety_version IS NOT NULL);
