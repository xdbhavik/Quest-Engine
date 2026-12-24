-- Roadmap blueprints (project plan, section 5.1) with decisions C11 and C12. Versions are written once and never
-- changed, and no table here holds user progress.
CREATE TABLE roadmaps (
    id                     uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id               uuid          NOT NULL,
    title                  varchar(120)  NOT NULL,
    goal_text              varchar(2000),
    visibility             varchar(16)   NOT NULL DEFAULT 'PRIVATE',
    share_token            varchar(64),
    theme_key              varchar(64),
    forked_from_roadmap_id uuid,
    latest_version_id      uuid,
    -- Deleting hides a roadmap. Its versions stay for the learners who are on them.
    deleted_at             timestamptz,
    created_at             timestamptz   NOT NULL DEFAULT now(),
    updated_at             timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT roadmaps_owner_fk FOREIGN KEY (owner_id) REFERENCES users (id),
    CONSTRAINT roadmaps_forked_from_fk FOREIGN KEY (forked_from_roadmap_id)
        REFERENCES roadmaps (id) ON DELETE SET NULL,
    CONSTRAINT roadmaps_share_token_key UNIQUE (share_token),
    CONSTRAINT roadmaps_visibility_known CHECK (visibility IN ('PRIVATE', 'UNLISTED', 'PUBLIC'))
);
CREATE INDEX roadmaps_owner_idx ON roadmaps (owner_id);

CREATE TABLE roadmap_versions (
    id                  uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    roadmap_id          uuid        NOT NULL,
    version_no          integer     NOT NULL,
    parent_version_id   uuid,
    created_by          varchar(16) NOT NULL,
    -- References an enrollment once that table exists.
    enrollment_scope_id uuid,
    constraints_json    jsonb,
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT roadmap_versions_roadmap_fk FOREIGN KEY (roadmap_id) REFERENCES roadmaps (id),
    CONSTRAINT roadmap_versions_number_key UNIQUE (roadmap_id, version_no),
    CONSTRAINT roadmap_versions_roadmap_id_key UNIQUE (roadmap_id, id),
    -- Including roadmap_id keeps a parent inside its own roadmap.
    CONSTRAINT roadmap_versions_parent_fk FOREIGN KEY (roadmap_id, parent_version_id)
        REFERENCES roadmap_versions (roadmap_id, id),
    CONSTRAINT roadmap_versions_number_positive CHECK (version_no >= 1),
    CONSTRAINT roadmap_versions_created_by_known CHECK (created_by IN ('USER', 'AI', 'REPLAN'))
);

ALTER TABLE roadmaps ADD CONSTRAINT roadmaps_latest_version_fk FOREIGN KEY (id, latest_version_id)
    REFERENCES roadmap_versions (roadmap_id, id);

CREATE TABLE nodes (
    id                uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    version_id        uuid          NOT NULL,
    node_key          uuid          NOT NULL,
    title             varchar(120)  NOT NULL,
    description       varchar(2000),
    tier              integer       NOT NULL,
    estimated_minutes integer       NOT NULL,
    xp_value          integer       NOT NULL,
    is_required_goal  boolean       NOT NULL,
    position_hint     jsonb,
    created_at        timestamptz   NOT NULL DEFAULT now(),
    updated_at        timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT nodes_version_fk FOREIGN KEY (version_id) REFERENCES roadmap_versions (id),
    CONSTRAINT nodes_key_per_version_key UNIQUE (version_id, node_key),
    CONSTRAINT nodes_tier_range CHECK (tier BETWEEN 1 AND 20),
    CONSTRAINT nodes_estimated_minutes_range CHECK (estimated_minutes BETWEEN 1 AND 10000),
    CONSTRAINT nodes_xp_value_range CHECK (xp_value BETWEEN 5 AND 100)
);

CREATE TABLE edges (
    id            uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    version_id    uuid        NOT NULL,
    from_node_key uuid        NOT NULL,
    to_node_key   uuid        NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),
    updated_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT edges_link_key UNIQUE (version_id, from_node_key, to_node_key),
    CONSTRAINT edges_from_node_fk FOREIGN KEY (version_id, from_node_key) REFERENCES nodes (version_id, node_key),
    CONSTRAINT edges_to_node_fk FOREIGN KEY (version_id, to_node_key) REFERENCES nodes (version_id, node_key),
    CONSTRAINT edges_not_to_itself CHECK (from_node_key <> to_node_key)
);

CREATE TABLE node_checklist_items (
    id                uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    node_id           uuid         NOT NULL,
    checklist_key     uuid         NOT NULL,
    label             varchar(160) NOT NULL,
    sort_order        integer      NOT NULL,
    estimated_minutes integer      NOT NULL,
    created_at        timestamptz  NOT NULL DEFAULT now(),
    updated_at        timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT node_checklist_items_node_fk FOREIGN KEY (node_id) REFERENCES nodes (id),
    CONSTRAINT node_checklist_items_key_per_node_key UNIQUE (node_id, checklist_key),
    CONSTRAINT node_checklist_items_minutes_range CHECK (estimated_minutes BETWEEN 1 AND 10000)
);

CREATE TABLE node_resources (
    id         uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    node_id    uuid          NOT NULL,
    kind       varchar(16)   NOT NULL,
    url        varchar(1000) NOT NULL,
    title      varchar(120)  NOT NULL,
    cost       varchar(16)   NOT NULL,
    language   varchar(35)   NOT NULL,
    level      varchar(16),
    sort_order integer       NOT NULL,
    created_at timestamptz   NOT NULL DEFAULT now(),
    updated_at timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT node_resources_node_fk FOREIGN KEY (node_id) REFERENCES nodes (id),
    CONSTRAINT node_resources_kind_known CHECK (kind IN ('DOC', 'VIDEO', 'PRACTICE')),
    CONSTRAINT node_resources_url_scheme CHECK (url ~* '^https?://'),
    CONSTRAINT node_resources_cost_known CHECK (cost IN ('FREE', 'PAID')),
    CONSTRAINT node_resources_level_known CHECK (level IN ('BEGINNER', 'INTERMEDIATE', 'ADVANCED'))
);
CREATE INDEX node_resources_node_idx ON node_resources (node_id);
