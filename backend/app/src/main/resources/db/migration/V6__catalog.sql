-- The curated catalog (task 1.5.5, decision C9): the goals that have a ready-made roadmap, their other names, and what
-- was approved for each version. The roadmaps themselves are ordinary roadmaps owned by the system account.
CREATE TABLE catalog_entries (
    id           uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    -- The folder of the template files. It never changes.
    template_key varchar(40)  NOT NULL,
    goal         varchar(120) NOT NULL,
    roadmap_id   uuid         NOT NULL,
    -- An entry is retired by setting this to false. Nothing deletes it.
    active       boolean      NOT NULL DEFAULT true,
    created_at   timestamptz  NOT NULL DEFAULT now(),
    updated_at   timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT catalog_entries_template_key_key UNIQUE (template_key),
    CONSTRAINT catalog_entries_template_key_format CHECK (template_key ~ '^[a-z0-9-]{1,40}$'),
    CONSTRAINT catalog_entries_roadmap_key UNIQUE (roadmap_id),
    CONSTRAINT catalog_entries_roadmap_fk FOREIGN KEY (roadmap_id) REFERENCES roadmaps (id)
);

-- The goal and its aliases. name_key is the name as it is compared, so no two entries answer to the same words.
CREATE TABLE catalog_names (
    id         uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    entry_id   uuid         NOT NULL,
    name       varchar(120) NOT NULL,
    name_key   varchar(120) NOT NULL,
    created_at timestamptz  NOT NULL DEFAULT now(),
    updated_at timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT catalog_names_name_key_key UNIQUE (name_key),
    CONSTRAINT catalog_names_entry_fk FOREIGN KEY (entry_id) REFERENCES catalog_entries (id) ON DELETE CASCADE
);
CREATE INDEX catalog_names_entry_idx ON catalog_names (entry_id);

-- Who approved the file a version was loaded from, and which file that was (task 1.5.7).
CREATE TABLE template_versions (
    id               uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    version_id       uuid        NOT NULL,
    content_sha256   varchar(64) NOT NULL,
    approved_by      varchar(80) NOT NULL,
    approved_on      date        NOT NULL,
    links_checked_on date        NOT NULL,
    created_at       timestamptz NOT NULL DEFAULT now(),
    updated_at       timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT template_versions_version_key UNIQUE (version_id),
    CONSTRAINT template_versions_version_fk FOREIGN KEY (version_id) REFERENCES roadmap_versions (id),
    CONSTRAINT template_versions_sha256_format CHECK (content_sha256 ~ '^[0-9a-f]{64}$')
);

-- Which nodes a starting level may be credited for, and the question that confirms it (task 1.5.4).
CREATE TABLE node_placement_rules (
    id         uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    version_id uuid         NOT NULL,
    node_key   uuid         NOT NULL,
    from_level varchar(16)  NOT NULL,
    question   varchar(300) NOT NULL,
    created_at timestamptz  NOT NULL DEFAULT now(),
    updated_at timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT node_placement_rules_node_key UNIQUE (version_id, node_key),
    CONSTRAINT node_placement_rules_node_fk FOREIGN KEY (version_id, node_key) REFERENCES nodes (version_id, node_key),
    CONSTRAINT node_placement_rules_level_known CHECK (from_level IN ('BEGINNER', 'INTERMEDIATE', 'ADVANCED'))
);

-- SYSTEM is the one account that owns curated roadmaps. It cannot sign in.
ALTER TABLE users DROP CONSTRAINT users_role_known;
ALTER TABLE users ADD CONSTRAINT users_role_known CHECK (role IN ('USER', 'ADMIN', 'SYSTEM'));
