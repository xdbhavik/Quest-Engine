-- Users' own keys for model providers (task 2.4b.1, conflict C25), one for each user and provider. The key is encrypted
-- with a secret that is never in this database, and the owner, provider and secret version are part of what is checked
-- on decryption, so a row copied to another user is useless. Deleting a user deletes their keys.
CREATE TABLE user_api_keys (
    id             uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id        uuid        NOT NULL,
    provider       varchar(16) NOT NULL,
    ciphertext     bytea       NOT NULL,
    nonce          bytea       NOT NULL,
    secret_version integer     NOT NULL,
    -- What the provider made of it when it was last used.
    status         varchar(16) NOT NULL DEFAULT 'ACTIVE',
    -- When the provider accepted it, before it was saved.
    checked_at     timestamptz NOT NULL DEFAULT now(),
    created_at     timestamptz NOT NULL DEFAULT now(),
    updated_at     timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT user_api_keys_user_fk FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT user_api_keys_one_per_provider UNIQUE (user_id, provider),
    CONSTRAINT user_api_keys_provider_known CHECK (
        provider IN ('ANTHROPIC', 'OPENAI', 'GEMINI', 'OPENROUTER', 'GROQ')),
    CONSTRAINT user_api_keys_status_known CHECK (status IN ('ACTIVE', 'REFUSED', 'NO_CREDIT')),
    CONSTRAINT user_api_keys_nonce_length CHECK (octet_length(nonce) = 12),
    -- The check value alone takes 16 bytes.
    CONSTRAINT user_api_keys_ciphertext_length CHECK (octet_length(ciphertext) > 16),
    CONSTRAINT user_api_keys_secret_version_positive CHECK (secret_version >= 1)
);

-- Whose key pays for a job. Every job so far was ours. There is no default, so that no code can forget to say.
ALTER TABLE generation_jobs ADD COLUMN key_source varchar(8) NOT NULL DEFAULT 'OURS';
ALTER TABLE generation_jobs ALTER COLUMN key_source DROP DEFAULT;
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_key_source_known CHECK (key_source IN ('OURS', 'OWN'));
-- A job paid for by its user takes nothing from our allowance, and any other job must.
ALTER TABLE generation_jobs ALTER COLUMN allowance_id DROP NOT NULL;
ALTER TABLE generation_jobs ADD CONSTRAINT generation_jobs_allowance_unless_own
    CHECK ((key_source = 'OWN') = (allowance_id IS NULL));
-- For counting a user's own-key jobs.
CREATE INDEX generation_jobs_own_idx ON generation_jobs (user_id, created_at) WHERE key_source = 'OWN';

ALTER TABLE ai_usage ADD COLUMN key_source varchar(8) NOT NULL DEFAULT 'OURS';
ALTER TABLE ai_usage ALTER COLUMN key_source DROP DEFAULT;
ALTER TABLE ai_usage ADD CONSTRAINT ai_usage_key_source_known CHECK (key_source IN ('OURS', 'OWN'));
