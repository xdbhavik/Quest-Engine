-- Accounts (project plan, section 5.1) and the daily budget (decision C2).
-- Email and username are stored trimmed and lowercased, so the unique keys ignore letter case.
CREATE TABLE users (
    id                   uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    email                varchar(254) NOT NULL,
    username             varchar(30)  NOT NULL,
    password_hash        varchar(255) NOT NULL,
    timezone             varchar(64)  NOT NULL,
    daily_budget_minutes integer      NOT NULL,
    current_streak       integer      NOT NULL DEFAULT 0,
    longest_streak       integer      NOT NULL DEFAULT 0,
    last_active_date     date,
    streak_freezes       integer      NOT NULL DEFAULT 0,
    total_xp             bigint       NOT NULL DEFAULT 0,
    role                 varchar(16)  NOT NULL DEFAULT 'USER',
    created_at           timestamptz  NOT NULL DEFAULT now(),
    updated_at           timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT users_email_key UNIQUE (email),
    CONSTRAINT users_username_key UNIQUE (username),
    CONSTRAINT users_email_lowercase CHECK (email = lower(email)),
    CONSTRAINT users_username_format CHECK (username ~ '^[a-z0-9_-]{3,30}$'),
    CONSTRAINT users_daily_budget_range CHECK (daily_budget_minutes BETWEEN 1 AND 1440),
    CONSTRAINT users_streaks_range CHECK (current_streak >= 0 AND longest_streak >= current_streak),
    CONSTRAINT users_streak_freezes_range CHECK (streak_freezes BETWEEN 0 AND 2),
    CONSTRAINT users_total_xp_range CHECK (total_xp >= 0),
    CONSTRAINT users_role_known CHECK (role IN ('USER', 'ADMIN'))
);
