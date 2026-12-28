-- One row for each piece of planning work (project plan, section 5.3). A worker claims a job with a lease and renews it
-- while working, so that a job whose worker dies can be taken up again. Times come from the database clock.
CREATE TABLE generation_jobs (
    id                 uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id            uuid         NOT NULL,
    kind               varchar(16)  NOT NULL,
    status             varchar(16)  NOT NULL DEFAULT 'QUEUED',
    attempts           integer      NOT NULL DEFAULT 0,
    input_json         jsonb        NOT NULL,
    result_version_id  uuid,
    error_code         varchar(64),
    error_details      jsonb,
    client_request_key varchar(128) NOT NULL,
    lease_owner        uuid,
    lease_expires_at   timestamptz,
    deadline_at        timestamptz  NOT NULL,
    created_at         timestamptz  NOT NULL DEFAULT now(),
    updated_at         timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT generation_jobs_user_fk FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT generation_jobs_result_fk FOREIGN KEY (result_version_id) REFERENCES roadmap_versions (id),
    -- A repeat of the same request finds the job it already has.
    CONSTRAINT generation_jobs_request_key UNIQUE (user_id, client_request_key),
    CONSTRAINT generation_jobs_kind_known CHECK (kind IN ('GENERATE', 'REPLAN', 'EXPAND')),
    CONSTRAINT generation_jobs_status_known CHECK (status IN ('QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED')),
    CONSTRAINT generation_jobs_attempts_not_negative CHECK (attempts >= 0),
    CONSTRAINT generation_jobs_lease_while_running CHECK (
        (status = 'RUNNING') = (lease_owner IS NOT NULL) AND (status = 'RUNNING') = (lease_expires_at IS NOT NULL)),
    CONSTRAINT generation_jobs_failed_has_error CHECK ((status = 'FAILED') = (error_code IS NOT NULL)),
    CONSTRAINT generation_jobs_details_have_code CHECK (error_details IS NULL OR error_code IS NOT NULL),
    CONSTRAINT generation_jobs_result_when_succeeded CHECK (result_version_id IS NULL OR status = 'SUCCEEDED')
);
-- The oldest queued job is claimed first.
CREATE INDEX generation_jobs_queued_idx ON generation_jobs (created_at, id) WHERE status = 'QUEUED';
-- What the sweeper looks for.
CREATE INDEX generation_jobs_lease_idx ON generation_jobs (lease_expires_at) WHERE status = 'RUNNING';
CREATE INDEX generation_jobs_deadline_idx ON generation_jobs (deadline_at) WHERE status IN ('QUEUED', 'RUNNING');
