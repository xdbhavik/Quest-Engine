# 0037. An enrollment pins a version, and progress is kept by stable keys

## Context

A learner's plan must survive edits, deletion and retirement of the roadmap, and blueprint tables hold no progress.

## Decision

- Enrolling pins the latest version the learner saw; a stale one gets 409. Nothing is copied.
- Progress rows name nodes and checklist items by stable key, with no foreign key to the blueprint tables.
- One active or paused enrollment for each learner and roadmap. A new one may follow a completed or abandoned one.
- Reads go through the enrollment, so they still work after the roadmap is deleted or retired
  ([0027](0027-roadmap-access-and-delete.md)).
- Locks are taken in the order user, roadmap, enrollment. A real change raises `progress_revision`.
- `PATCH /api/enrollments/{id}` changes the daily minutes or target date, or abandons. Cost and language cannot be
  changed yet.

**Differs from the plans:** `PATCH /api/enrollments/{id}` is in the API table but in no package. Enrollments have columns
the data model does not list, and enrolling takes a `versionId`.

## Source

Project plan §2, §5.2, §7, §11; implementation plan 1.7.1, 1.7.2, 1.7.7, 1.7.8.
