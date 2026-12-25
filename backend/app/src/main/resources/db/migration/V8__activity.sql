-- What a learner did on each of their local days (project plan, sections 5.2 and 9.2). One row for a user and a day,
-- whatever the enrollment. xp_earned stays 0 until the XP ledger exists.
CREATE TABLE daily_activity_log (
    id              uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         uuid        NOT NULL,
    activity_date   date        NOT NULL,
    tasks_completed integer     NOT NULL DEFAULT 0,
    xp_earned       integer     NOT NULL DEFAULT 0,
    qualifying      boolean     NOT NULL DEFAULT false,
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT daily_activity_log_user_fk FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT daily_activity_log_day_key UNIQUE (user_id, activity_date),
    CONSTRAINT daily_activity_log_tasks_not_negative CHECK (tasks_completed >= 0),
    CONSTRAINT daily_activity_log_xp_not_negative CHECK (xp_earned >= 0)
);

-- The learner's local date of the first completion. It is never cleared, so that nothing counts twice.
ALTER TABLE node_progress ADD COLUMN counted_on date;
ALTER TABLE checklist_progress ADD COLUMN counted_on date;
-- An item that is ticked off and then cleared keeps its row.
ALTER TABLE checklist_progress ALTER COLUMN done_at DROP NOT NULL;
