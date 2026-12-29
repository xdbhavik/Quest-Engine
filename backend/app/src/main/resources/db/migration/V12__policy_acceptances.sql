-- Which version of the privacy policy and terms each user accepted, and when (task 2.2.8). The text itself is a file.
CREATE TABLE policy_acceptances (
    id          uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     uuid        NOT NULL,
    version     integer     NOT NULL,
    accepted_at timestamptz NOT NULL DEFAULT now(),
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT policy_acceptances_user_fk FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT policy_acceptances_version_key UNIQUE (user_id, version),
    CONSTRAINT policy_acceptances_version_positive CHECK (version >= 1)
);

-- Since when the user shares generated plans with others (task 2.2.6). Null is off, which is how every account starts:
-- accepting the policy does not turn it on.
ALTER TABLE users ADD COLUMN cache_sharing_since timestamptz;
