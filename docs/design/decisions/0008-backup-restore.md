# 0008. Restore beside the target, then swap

## Context

A restore must be tested, and a bad backup must not destroy good data.

## Decision

`restore.sh` restores into a new database and renames it only after success. Replacing an existing one needs `--overwrite`. `restore-test.sh` compares every table by row count and checksum.

## Alternatives considered

Restoring over the live database: a failed restore would leave it damaged.

## Consequences

Managed backups are still to be turned on. Restoring revives sessions, so the runbook clears them first.

## Source

project plan §13; implementation plan, task 1.1.4.
