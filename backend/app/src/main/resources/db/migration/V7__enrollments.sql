-- A learner's run through one pinned version, and their progress (project plan, section 5.2). Blueprint tables hold no
-- progress. Nodes and checklist items are named by their stable keys, so that progress can carry over to a later
-- version, and so have no foreign key to the blueprint tables.
CREATE TABLE enrollments (
    id                uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id           uuid        NOT NULL,
    roadmap_id        uuid        NOT NULL,
    version_id        uuid        NOT NULL,
    status            varchar(16) NOT NULL DEFAULT 'ACTIVE',
    plan_source       varchar(16) NOT NULL,
    starting_level    varchar(16) NOT NULL,
    target_date       date,
    daily_minutes     integer     NOT NULL,
    free_only         boolean     NOT NULL DEFAULT false,
    resource_language varchar(35),
    progress_revision bigint      NOT NULL DEFAULT 0,
    started_at        timestamptz NOT NULL DEFAULT now(),
    created_at        timestamptz NOT NULL DEFAULT now(),
    updated_at        timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT enrollments_user_fk FOREIGN KEY (user_id) REFERENCES users (id),
    -- Including roadmap_id keeps the pinned version inside the enrolled roadmap.
    CONSTRAINT enrollments_version_fk FOREIGN KEY (roadmap_id, version_id)
        REFERENCES roadmap_versions (roadmap_id, id),
    CONSTRAINT enrollments_status_known CHECK (status IN ('ACTIVE', 'PAUSED', 'COMPLETED', 'ABANDONED')),
    CONSTRAINT enrollments_plan_source_known CHECK (plan_source IN ('CURATED', 'MANUAL')),
    CONSTRAINT enrollments_starting_level_known CHECK (starting_level IN ('BEGINNER', 'INTERMEDIATE', 'ADVANCED')),
    CONSTRAINT enrollments_daily_minutes_range CHECK (daily_minutes BETWEEN 1 AND 1440),
    CONSTRAINT enrollments_progress_revision_not_negative CHECK (progress_revision >= 0)
);
-- One live enrollment for each learner and roadmap. A finished or abandoned one does not block a new start.
CREATE UNIQUE INDEX enrollments_live_key ON enrollments (user_id, roadmap_id) WHERE status IN ('ACTIVE', 'PAUSED');
CREATE INDEX enrollments_user_idx ON enrollments (user_id, started_at);

CREATE TABLE node_progress (
    id                    uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    enrollment_id         uuid        NOT NULL,
    node_key              uuid        NOT NULL,
    state                 varchar(16) NOT NULL,
    started_at            timestamptz,
    completed_at          timestamptz,
    prerequisite_reopened boolean     NOT NULL DEFAULT false,
    created_at            timestamptz NOT NULL DEFAULT now(),
    updated_at            timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT node_progress_enrollment_fk FOREIGN KEY (enrollment_id) REFERENCES enrollments (id),
    CONSTRAINT node_progress_node_key UNIQUE (enrollment_id, node_key),
    CONSTRAINT node_progress_state_known CHECK (state IN ('LOCKED', 'AVAILABLE', 'IN_PROGRESS', 'COMPLETED'))
);

-- Keyed by the stable checklist key rather than an item ID (decision C11). A key is unique within its node.
CREATE TABLE checklist_progress (
    id            uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    enrollment_id uuid        NOT NULL,
    node_key      uuid        NOT NULL,
    checklist_key uuid        NOT NULL,
    done_at       timestamptz NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),
    updated_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT checklist_progress_enrollment_fk FOREIGN KEY (enrollment_id) REFERENCES enrollments (id),
    CONSTRAINT checklist_progress_item_key UNIQUE (enrollment_id, node_key, checklist_key)
);

-- Nodes a learner was credited for when enrolling. Credit is not completion: it earns nothing.
CREATE TABLE placement_credits (
    id            uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    enrollment_id uuid        NOT NULL,
    node_key      uuid        NOT NULL,
    basis         varchar(16) NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),
    updated_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT placement_credits_enrollment_fk FOREIGN KEY (enrollment_id) REFERENCES enrollments (id),
    CONSTRAINT placement_credits_node_key UNIQUE (enrollment_id, node_key),
    CONSTRAINT placement_credits_basis_known CHECK (basis IN ('SELF_CONFIRMED'))
);

-- The reference deferred by V5: a version made for one enrollment by a re-plan.
ALTER TABLE roadmap_versions ADD CONSTRAINT roadmap_versions_enrollment_scope_fk
    FOREIGN KEY (enrollment_scope_id) REFERENCES enrollments (id);
