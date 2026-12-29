# 0048: How a plan is generated

Accepted 2026-12-29 (package 2.4). Settles conflict C15. Builds on [0045](0045-generation-jobs.md),
[0046](0046-plan-cache-and-policy.md) and [0047](0047-allowance-and-spend.md).

## Context

The plans name Spring AI but no provider (§3, C15). The user asked for Anthropic, Google Gemini, OpenAI, OpenRouter and
Groq.

## Decisions

- **Connectors.** Spring AI 1.1.8's Anthropic and OpenAI libraries, not their starters. Gemini, OpenRouter and Groq use
  the OpenAI connector at their compatible addresses, which are fixed in code.
- **One active model**, `ai.model` as `provider/model-id`, from the list `ai.models`. No fallback. A job keeps the model
  it was created with.
- **One call, one client.** The key is an argument of each call. Each call builds its own connector and HTTP client and
  closes them: no redirects, cookies or proxy, and no retries in the library. Spring AI logging is off, since it can
  log prompts.
- **Keys** come from the environment (`.env.example` lists the names). They are masked in settings objects.
- **Bounds.** Output is capped by each provider's own field; a prompt too large for the input cap is not sent. A call
  takes at most 60 s and never more than the job has left on the database clock. Usage is reported before parsing.
- **Retries** are the job's. The next attempt is given codes and positions of what was wrong (`V16`, `retry_errors`),
  not the rejected draft.
- **Input.** Rules go in the system message; the user's values go as one JSON object declared as data, without the raw
  goal. The prompt is versioned (`generator/v1.md`).
- **Checks** in order: schema, graph gates, sizes and minutes, resources, safety. Keys and XP are the server's. Links
  outside the configured hosts are dropped.
- **Save.** The plan is saved in the transaction that finishes the job (job, user, roadmap). `PlanGenerated` is
  published only for a shareable request.
- **Off** unless a model is chosen, its key is set and a `SafetyReview` exists. Package 2.5 supplies that, so nothing
  generates yet.

The default model is a placeholder. Token caps (45,000 in, 24,000 out), plan sizes and prices are **placeholders**.

## Not proven

No real provider has been called. Unknown until a call with each key: that it accepts our requests, how Gemini counts
thinking tokens, speed, quality and price. Spring AI 1.1.8 predates current models, cannot set reasoning effort for
Anthropic, and its free support has ended (C1, 4.8.7). The answers the tests replay are hand-written.

## Known limits

A call that the provider rejects (bad key, no credit, busy) is still costed at its maximum, and a busy provider is
retried without a pause. A burst of rejections can therefore reach the daily spend limit with nothing spent. Changing
this is the user's decision.

## What later packages must do

- **2.4b:** give a job a key source; choose the key by the job's owner at each call; do not require our key for an
  own-key job; do not publish its plan. A 403 from OpenRouter may mean moderation rather than a bad key: separate them.
- **2.5:** supply `SafetyReview`, and make severe refusals final instead of retried.
- **2.6:** build the job input, hide the saved roadmap until it is accepted, label links unverified and show a timeline
  shortfall.

## Source

Project plan §3, §7, §10, §13, §15; implementation plan 2.4; conflicts C1 and C15.
