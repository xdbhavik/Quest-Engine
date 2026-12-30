# 0051: Word rules and a model check before and after generation

Accepted 2026-12-29 (package 2.5). Builds on [0046](0046-plan-cache-and-policy.md) to [0049](0049-own-provider-keys.md). Changes
two things in 0047 and 0048: an attempt may make up to three model calls, and its cost is their sum.

## Context

A plan must be safe before anyone sees it (§7, §10). Word lists alone miss conditions and other languages; a model alone
can be talked round.

## Decisions

- **A person's policy switches it on.** [The policy file](../../content/safety-policy.md) holds what is blocked and every
  word a user reads. It needs an approval of its exact content; health plans need a second, from a qualified reviewer.
  None ships, so **generation is off**. No agent writes this wording or an approval.
- **Two checks, both ways.** Our word rules and a short model check judge the request before generation and the draft
  after it. The model can add a concern but cannot clear what our rules flag. Unsure counts as health, and a finding
  stays with the job across retries. A check that fails or cannot be read lets nothing through.
- **Health plans** get the approved disclaimer as their first step, added by the server, and the approved advice to
  consult a professional. Our code, not the model, compares targets with the approved limits; a target with no approved
  measure is refused. Health plans are never shared, and neither is a plan with any target about a body.
- **Refusals.** Blocked content ends the job; only target problems are retried. A refused draft is not stored or logged.
  The job answers with the policy's words.
- **Cost.** The check uses the job's own model and key: an own-key job never uses ours. The maximum of all three calls is
  reserved and stays until every token count is known. One plan is still one unit of allowance.
- **Version.** The policy's number and file hash, the health approval and our rules' version form the safety version. It
  is stored with the plan and is part of the cache key.

## What later packages must do

- **2.6:** answer "unavailable" when `CurrentVersions.of(model)` is empty; use the cache only with it; show `message`,
  `healthNotice` and the disclaimer before acceptance; refuse a preview judged under an older version; keep a generated
  roadmap hidden until accepted; repeat the leak test on the preview.
- **2.7 and 3.1.4:** use the same review.

## Limits

No real model has run the check, so how well it judges is unproven: unlisted conditions, lookalike letters and most
languages other than English rest on it. Our word and number lists are English and are placeholders. Any weight or
calorie figure in a request counts as health, so some harmless requests are refused until health is approved. A long
non-Latin draft may not fit the check's token cap, and a third attempt may run out of time.

Two gaps rest on the model. A draft target it reports as not about a body is saved privately without a disclaimer. In
"Be 45 kg by summer without bread" the food word hides the target from our rules, so fix that before generation opens
(count food as the object only when the number is "of" it). Commit `c4bb3fe` did so for "Get down to 45 kg without
bread" and the like. Tested again on 2026-12-30: the sentence with "Be" still reaches generation if the model misses it.

## Before generation is opened

Write and approve the policy; have a reviewer approve the health part (2.5.5); list real models and keys; and run a paid
trial of the check, asking the user with an amount first.
