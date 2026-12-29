# 0049: Users' own provider keys, and what a rejected call costs

Accepted 2026-12-29 (package 2.4b). Settles C25. Builds on [0047](0047-allowance-and-spend.md) and
[0048](0048-generation-worker.md), and **replaces 0048's "Known limits"**.

## Context

The user asked for both our keys and each user's own, with users' keys never leaked or used by anyone else, however
many users are active. The project plan reserves allowance for every new job and has no key table (§4.1, §5, §7, §11);
this record overrides it for own-key jobs.

## Decisions

- **Storage.** One key per user and provider, AES-256-GCM with a random nonce. Owner, provider and secret version are
  authenticated, so a row copied to another user does not decrypt. The secret is in the environment, never the database.
- **Never shown again.** Only provider, date and status are returned. A new key is checked with the provider at a fixed
  address before it is saved, and does not overwrite a change made while it was being checked.
- **Isolation.** The key is read just before each call by the job's owner, and each call has its own client. A job never
  falls back to our key.
- **Choice.** A request takes "ours" or "mine" with a model from our list (`JobService.submit`; 2.6 calls it).
- **Accounting.** Own-key jobs use none of our allowance or spend limit. The token caps apply and usage is recorded.
  Each user may have one own-key job open and start 10 a day per provider (placeholders). Their plans are not shared.
- **Off by default.** It needs `USER_KEYS_SECRET_V1` and the provider listed in `own-keys.providers`, which is empty. A
  provider is listed only after someone has checked its terms.
- **Rejected calls** (401, 402, 403, 429, no connection) cost nothing, for either kind of key. Timeouts, 5xx and answers
  we cannot read keep the maximum. A retry after a busy provider waits (`V18`, `not_before`), honouring `Retry-After`
  within a cap and the job's deadline. A 403 from OpenRouter can mean moderation or a used-up budget rather than a bad
  key, and they are told apart.
- **Logs.** Spring's web client, JDBC parameter and Tomcat request logging are held above the levels that would print
  keys or prompts.

## Limits

A key is in server memory during a call, and Java cannot reliably wipe it. Someone with both the database and the secret
can read keys. A key already sent with a call finishes that call after it is removed.

## Not proven

No real provider or key has been used. Google's answer to a wrong key is recognised from community reports. An OpenAI
key without permission to list models would probably be refused when saved. OpenRouter management keys are not refused.

## What later packages must do

- **2.6:** mask the generation request type and test over HTTP: Spring MVC logs request objects through `toString` at
  DEBUG (shortened) and TRACE (in full). Pass the key source and model to `JobService.submit`.
- **4.7.4:** removing a key while its account is being deleted fails on the foreign key instead of answering 204;
  handle the missing user.

## Operation

[Runbook](../../runbooks/own-keys.md).
