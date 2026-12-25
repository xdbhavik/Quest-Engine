# 0032. Curated roadmaps are approved template files loaded at startup

## Context

Common goals are served ready-made, never generated, and any number of them must be addable without code changes. The
user writes and approves the content.

## Decision

- One JSON file per template version, under `resources/catalog/<template>/`. No goal is named in code.
- A version loads only with `v<n>.approval.json` holding the hash of its content, the reviewer and dates. Any edit voids
  it. Only people create approvals.
- Templates pass the same validation, text and URL rules as user saves, plus curated rules: description, checklist and
  resource per node, and required goals never creditable by placement.
- Loading is at startup, one transaction per version under an advisory lock. A problem in one version is logged, keeps
  the last good one and holds back that template's later versions. A database failure stops startup.
- Node and item keys are UUIDs derived from `template/node[/item]`, so they are stable across versions and environments.
- Starting levels are BEGINNER, INTERMEDIATE and ADVANCED (neither plan names them).

## Consequences

Adding a goal needs a rebuild and redeploy; an admin screen would be new scope. Adjusting to a learner happens at
enrollment (1.7), never by changing the template.

**Differs from the plans:** three tables beyond C9's `catalog_entries`; keys derived rather than random (1.4.3).

## Source

Project plan §4.1, §7; implementation plan 1.5.5 to 1.5.7, C3, C9.
