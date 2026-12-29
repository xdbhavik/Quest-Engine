# 0045. Planning work runs as jobs held in PostgreSQL

## Context

A model call takes tens of seconds and costs money, and the instance doing it can die. Neither plan names a queue.

## Decision

- A job is a row in `generation_jobs`. A repeat with the same request key and content returns the same job; other
  content under that key is refused.
- A worker claims the oldest queued job with `SKIP LOCKED`, counting one attempt, and holds a renewed lease. No
  transaction is open while the work runs.
- One method finishes a job. In one transaction it locks the job row, checks the lease and the deadline, saves the
  result and sets the status, so a late worker writes nothing. The transaction has a time limit.
- The job row is locked first. Code that saves a result may then lock other rows; no code may lock a user or a roadmap
  and then an existing job.
- A sweeper returns expired leases to the queue and fails jobs after three attempts or past their deadline, which is
  counted from submission. An attempt cut off by a restart counts; one released before it began does not.
- A short database failure while saving is retried with the lease still renewed. A permanent one records a fixed error
  instead of repeating paid work.
- A kind of job is claimed only if a handler for it exists. None does until package 2.4, so nothing runs yet.
- Progress is read by `GET /api/jobs/{id}` or a server-sent event stream. Neither returns input or error details. A
  stream checks access when it opens and ends within 60 seconds, so it can outlast a sign-out by that long.

## Consequences

No new service or dependency. If the database is still failing while an instance shuts down, a finished result is lost
and the work, and its cost, can repeat. There is no database socket timeout, which would affect the whole app, so after a silent
network loss the job is freed but its worker thread stays stuck. There is no cancel endpoint; package 2.3 decides. Timings and limits other than
three attempts and three minutes are placeholders.

## Source

Project plan §5.3, §7, §11, §13; implementation plan 2.1.
