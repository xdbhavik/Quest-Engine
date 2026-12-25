# Writing a template

A template is the ready-made roadmap for one common goal. It is a JSON file in the repository:

```
backend/app/src/main/resources/catalog/<template>/v1.json            the content
backend/app/src/main/resources/catalog/<template>/v1.approval.json   written by approve.sh
```

`<template>` is a name of your choosing: lowercase letters, digits and hyphens, at most 40. A new goal is only a new
folder. No code, configuration or script names a template.

## Steps

1. Write `v1.json` as below. Text must be your own or properly licensed: link to resources, do not copy course text.
2. Open every link. Then run `scripts/content/approve.sh <template> 1 "<your handle>"`.
3. Commit both files, rebuild and redeploy. The [runbook](../runbooks/catalog.md) says what the log then shows.

A loaded version never changes. To change anything, including an alias, copy it to `v2.json`, set `"version": 2`, edit
and approve it. Versions are numbered from 1 without gaps.

## Example

This example is made up. A test loads it, so it stays valid.

```json
{
  "template": "sourdough-basics",
  "version": 1,
  "goal": "Bake sourdough bread",
  "aliases": ["Sourdough", "Sourdough baking"],
  "title": "Sourdough from the start",
  "summary": "From a new starter to a loaf you can repeat.",
  "nodes": [
    {
      "key": "starter",
      "title": "Keep a starter",
      "description": "Make a starter and feed it until it rises predictably.",
      "tier": 1,
      "estimatedMinutes": 90,
      "requiredGoal": false,
      "prerequisites": [],
      "placement": {
        "from": "INTERMEDIATE",
        "question": "Have you kept a starter alive for a month?"
      },
      "checklist": [
        { "key": "mix", "label": "Mix flour and water", "estimatedMinutes": 15 },
        { "key": "feed", "label": "Feed it for a week", "estimatedMinutes": 75 }
      ],
      "resources": [
        {
          "kind": "DOC",
          "url": "https://example.com/starter-guide",
          "title": "Starter guide",
          "cost": "FREE",
          "language": "en",
          "level": "BEGINNER"
        },
        {
          "kind": "VIDEO",
          "url": "https://example.com/starter-video",
          "title": "Starter video",
          "cost": "PAID",
          "language": "en",
          "level": "BEGINNER"
        }
      ]
    },
    {
      "key": "first-loaf",
      "title": "Bake a loaf",
      "description": "Mix, fold, shape and bake one loaf, and note what you would change.",
      "tier": 1,
      "estimatedMinutes": 240,
      "requiredGoal": true,
      "prerequisites": ["starter"],
      "checklist": [
        { "key": "dough", "label": "Mix and fold the dough", "estimatedMinutes": 60 },
        { "key": "bake", "label": "Shape, proof and bake", "estimatedMinutes": 180 }
      ],
      "resources": [
        {
          "kind": "PRACTICE",
          "url": "https://example.com/first-loaf",
          "title": "Worked recipe",
          "cost": "FREE",
          "language": "en"
        }
      ]
    }
  ]
}
```

## Fields

Every field is required unless it says otherwise. An unknown or repeated field is refused, and so is a number written as
text.

| Field | Rule |
| --- | --- |
| `template` | The folder name |
| `version` | The number in the file name |
| `goal` | At most 120 characters |
| `aliases` | Other names for the goal, at most 20 (placeholder). May be empty |
| `title`, `summary` | The roadmap's title (120) and description (2000) |
| `nodes` | 1 to 200. All `prerequisites` together at most 1000 |

No goal or alias may repeat another, in this template or any other. Names are compared ignoring letter case and runs of
spaces.

| Node field | Rule |
| --- | --- |
| `key` | Lowercase letters, digits and hyphens, at most 40. **Keep it the same in later versions**: progress follows it |
| `title`, `description` | At most 120 and 2000 characters |
| `tier` | 1 to 20 |
| `estimatedMinutes` | 1 to 10000 |
| `requiredGoal` | `true` for an outcome every learner must reach |
| `prerequisites` | Keys of the nodes that come first. May be empty |
| `placement` | Optional. Without it the node is never credited |
| `checklist` | 1 to 20 items: `key` (same rules, keep it between versions), `label` (160), `estimatedMinutes` |
| `resources` | 1 to 10, in order of preference; list alternatives as further entries |

A template can have at most 1000 checklist items and 600 resources.

**The graph** must have no cycle, and every node must lead to a required goal that has nothing after it.

**Resources.** `kind` is `DOC`, `VIDEO` or `PRACTICE`. `cost` is `FREE` or `PAID`. `level` is optional: `BEGINNER`,
`INTERMEDIATE` or `ADVANCED`. `language` is a code such as `en`. `title` is at most 120 characters. `url` is an `http` or
`https` address in ASCII, with no user name or password and at most 1000 characters; it appears once in a node. The server
never opens it, so a person must.

**Placement.** `from` is the lowest starting level that may be credited for the node: `BEGINNER`, `INTERMEDIATE` or
`ADVANCED`. `question` (300) is what the learner is asked to confirm. A required goal cannot have a placement. Every
prerequisite of a creditable node must be creditable from the same level or a lower one.

The whole file is at most 4 MB.
