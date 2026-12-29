-- How often a user has saved or removed a key for a provider (task 2.4b.2). A key is checked with its provider before it
-- is saved, which takes time; it is saved only if this number has not changed since. The row therefore outlives the key,
-- and goes only with the user. No row means no change so far.
CREATE TABLE user_key_changes (
    user_id  uuid        NOT NULL,
    provider varchar(16) NOT NULL,
    changes  bigint      NOT NULL DEFAULT 1,
    CONSTRAINT user_key_changes_pk PRIMARY KEY (user_id, provider),
    CONSTRAINT user_key_changes_user_fk FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT user_key_changes_positive CHECK (changes >= 1)
);
