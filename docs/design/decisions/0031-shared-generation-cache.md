# 0031. Generated roadmaps are cached and shared between users

Status: decided by the user on 2026-12-25. Not built. It belongs to package 2.2.

## Context

Many people ask for the same skill, and generating the same roadmap for each costs time and money. The sources keep the
generation cache private to one user.

## Decision

A validated generated blueprint may be reused for other users who ask for the same thing. This replaces the private-only
cache rule. Progress is never cached or shared.

## Differs from the sources

Project plan §4.1 (the user's private cache) and §7 step 1; implementation plan 2.2.2 (cache keyed by user) and 2.2.4
(never share entries between users). Neither document is edited; this record states the difference.

## What 2.2 must settle before building it

These are proposed safeguards, to be agreed in the 2.2 plan.

- **Consent:** whether users opt in to their generated roadmap being reused, and how they withdraw.
- **Anonymising:** goal text and free-text constraints can hold personal details. A shared key and blueprint must not
  carry them, including inside generated titles and descriptions.
- **Matching:** what counts as "the same" request: normalized goal, constraints, model, generator, validation and safety
  policy versions.
- **Safety:** only plans that pass safety review are shared (2.5); a policy change invalidates them; a bad entry can be
  withdrawn.
- **Release test 2:** its isolation check must be rewritten to say what may be shared and prove that nothing else is.
- **Deletion:** what happens to shared entries when the author deletes their account (4.7).
