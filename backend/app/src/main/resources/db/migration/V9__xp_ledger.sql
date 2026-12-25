-- Every award of XP (project plan, sections 5.2 and 9.1). users.total_xp is a cached sum of the amounts.
-- node_key names the node whose completion earned the award. award_key says what was rewarded, so that each thing is
-- paid once for an enrollment (decision C8): the node key, the tier number or the roadmap id.
CREATE TABLE xp_ledger (
    id            uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id       uuid        NOT NULL,
    enrollment_id uuid        NOT NULL,
    node_key      uuid        NOT NULL,
    reason        varchar(16) NOT NULL,
    award_key     varchar(64) NOT NULL,
    amount        integer     NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT xp_ledger_user_fk FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT xp_ledger_enrollment_fk FOREIGN KEY (enrollment_id) REFERENCES enrollments (id),
    CONSTRAINT xp_ledger_reason_known CHECK (reason IN ('NODE', 'TIER', 'ROADMAP')),
    CONSTRAINT xp_ledger_amount_positive CHECK (amount > 0),
    CONSTRAINT xp_ledger_award_key UNIQUE (enrollment_id, reason, award_key)
);
CREATE INDEX xp_ledger_user_idx ON xp_ledger (user_id);

-- Rows are never changed or removed. The one exception is deleting an account: that transaction first names the user
-- with set_config('quest_engine.deleting_user', <user id>, true), and may then delete that user's rows only.
CREATE FUNCTION xp_ledger_append_only() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.user_id::text = current_setting('quest_engine.deleting_user', true) THEN
            RETURN OLD;
        END IF;
    END IF;
    RAISE EXCEPTION 'xp_ledger is append-only: % refused', TG_OP USING ERRCODE = 'restrict_violation';
END
$$;

CREATE TRIGGER xp_ledger_no_change BEFORE UPDATE OR DELETE ON xp_ledger
    FOR EACH ROW EXECUTE FUNCTION xp_ledger_append_only();
CREATE TRIGGER xp_ledger_no_truncate BEFORE TRUNCATE ON xp_ledger
    FOR EACH STATEMENT EXECUTE FUNCTION xp_ledger_append_only();
