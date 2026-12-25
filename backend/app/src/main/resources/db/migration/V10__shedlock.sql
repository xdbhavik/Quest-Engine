-- One row for each scheduled job, so that only one instance runs it at a time. The columns are ShedLock's own schema;
-- it writes UTC times taken from the database clock.
CREATE TABLE shedlock (
    name       varchar(64)  NOT NULL,
    lock_until timestamp    NOT NULL,
    locked_at  timestamp    NOT NULL,
    locked_by  varchar(255) NOT NULL,
    PRIMARY KEY (name)
);
