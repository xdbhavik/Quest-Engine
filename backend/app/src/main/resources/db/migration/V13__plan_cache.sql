-- Generated plans shared between users (tasks 2.2.2 to 2.2.12, decision 0031). An entry says what was asked and with
-- which versions it was made, never who asked, in which job, or which roadmap has it.
CREATE TABLE plan_cache (
    id                 uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    topic              varchar(80)  NOT NULL,
    starting_level     varchar(16)  NOT NULL,
    language           varchar(5)   NOT NULL,
    cost               varchar(16)  NOT NULL,
    model              varchar(100) NOT NULL,
    generator_version  varchar(100) NOT NULL,
    validation_version varchar(100) NOT NULL,
    safety_version     varchar(100) NOT NULL,
    -- Erased when an operator withdraws the entry. The row stays until it expires, so the plan is not shared again.
    blueprint          jsonb,
    state              varchar(16)  NOT NULL DEFAULT 'ACTIVE',
    expires_at         timestamptz  NOT NULL,
    created_at         timestamptz  NOT NULL DEFAULT now(),
    updated_at         timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT plan_cache_key UNIQUE (topic, starting_level, language, cost, model, generator_version,
        validation_version, safety_version),
    CONSTRAINT plan_cache_level_known CHECK (starting_level IN ('BEGINNER', 'INTERMEDIATE', 'ADVANCED')),
    CONSTRAINT plan_cache_language_format CHECK (language = 'any' OR language ~ '^[a-z]{2}(-[A-Z]{2})?$'),
    CONSTRAINT plan_cache_cost_known CHECK (cost IN ('FREE_ONLY', 'ANY')),
    CONSTRAINT plan_cache_state_known CHECK (state IN ('ACTIVE', 'REPORTED', 'WITHDRAWN')),
    CONSTRAINT plan_cache_blueprint_until_withdrawn CHECK ((state = 'WITHDRAWN') = (blueprint IS NULL))
);
CREATE INDEX plan_cache_expiry_idx ON plan_cache (expires_at);

-- Who shared an entry. Private, and only for removing it: nothing returns it. Deleting a user does not cascade here, so
-- that an account deletion that forgets the user's entries fails instead of leaving them shared.
CREATE TABLE cache_contributions (
    id         uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    entry_id   uuid        NOT NULL,
    user_id    uuid        NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT cache_contributions_entry_fk FOREIGN KEY (entry_id) REFERENCES plan_cache (id) ON DELETE CASCADE,
    CONSTRAINT cache_contributions_user_fk FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT cache_contributions_entry_key UNIQUE (entry_id)
);
CREATE INDEX cache_contributions_user_idx ON cache_contributions (user_id);

-- What happened to entries. It outlives them, so entry_id has no foreign key. It holds no user and no text a user
-- wrote: reason is a code. The roadmap is the copy that was served or reported, and goes when that roadmap is deleted.
CREATE TABLE cache_events (
    id                 uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    entry_id           uuid         NOT NULL,
    kind               varchar(16)  NOT NULL,
    reason             varchar(32),
    model              varchar(100) NOT NULL,
    generator_version  varchar(100) NOT NULL,
    validation_version varchar(100) NOT NULL,
    safety_version     varchar(100) NOT NULL,
    roadmap_id         uuid,
    created_at         timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT cache_events_roadmap_fk FOREIGN KEY (roadmap_id) REFERENCES roadmaps (id) ON DELETE SET NULL,
    CONSTRAINT cache_events_kind_known CHECK (kind IN ('SHARED', 'SERVED', 'REPORTED', 'RESTORED', 'WITHDRAWN')),
    CONSTRAINT cache_events_reason_is_a_code CHECK (reason ~ '^[A-Z_]{1,32}$'),
    CONSTRAINT cache_events_withdrawn_has_reason CHECK (kind <> 'WITHDRAWN' OR reason IS NOT NULL),
    CONSTRAINT cache_events_roadmap_of_a_copy CHECK (roadmap_id IS NULL OR kind IN ('SERVED', 'REPORTED')),
    CONSTRAINT cache_events_once_per_copy UNIQUE (roadmap_id, kind)
);
CREATE UNIQUE INDEX cache_events_shared_once ON cache_events (entry_id) WHERE kind = 'SHARED';
CREATE INDEX cache_events_entry_idx ON cache_events (entry_id);

-- Null unless the version is a copy from the cache, exactly as it was served.
ALTER TABLE roadmap_versions ADD COLUMN origin varchar(16);
ALTER TABLE roadmap_versions ADD CONSTRAINT roadmap_versions_origin_known CHECK (origin IN ('CACHE'));
ALTER TABLE enrollments DROP CONSTRAINT enrollments_plan_source_known;
ALTER TABLE enrollments ADD CONSTRAINT enrollments_plan_source_known
    CHECK (plan_source IN ('CURATED', 'MANUAL', 'CACHED'));
