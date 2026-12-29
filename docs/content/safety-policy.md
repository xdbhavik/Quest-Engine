# Writing the safety policy

The safety policy says what may be planned, and holds every word a user reads when something may not. It is a JSON file in
the repository, with two approvals:

```
backend/app/src/main/resources/safety/v1.json                    the policy
backend/app/src/main/resources/safety/v1.policy.approval.json    by whoever is responsible for the policy
backend/app/src/main/resources/safety/v1.health.approval.json    by a qualified reviewer, such as a doctor or dietitian
```

People write and approve it, not an agent or a tool. **Without the first approval nothing is generated.** Without the second,
requests about health are refused with `refusals.healthUnavailable`, and other topics work.

## Steps

1. Write `v1.json` as below.
2. The person responsible reads it and runs `scripts/content/approve-safety.sh 1 policy "<handle>"`.
3. The qualified reviewer reads it and runs `scripts/content/approve-safety.sh 1 health "<handle>"`. This can come later.
4. Commit the files, rebuild and redeploy. The log says at startup which parts are in force, or what is wrong.

Any edit voids both approvals. To change anything, copy the file to `v2.json`, edit it and have it approved again. If the
newest approved version cannot be used, generation stops: an older one is not used instead.

## Fields

Text is one line without line breaks or outer spaces. An unknown, repeated, missing or blank field is refused, and so is
a number written as text.

| Field | What it is | At most |
| --- | --- | --- |
| `healthDefinition` | What counts as a goal about health or near it. The model that checks requests and plans is given this | 600 |
| `blocked` | The categories that are never planned, 1 to 20 of them | |
| `blocked[].code` | A fixed name in capital letters and underscores. Users never see it | 64 |
| `blocked[].definition` | What belongs to the category. The model is given this | 600 |
| `blocked[].message` | What the user is told, in plain words | 600 |
| `refusals.request` | What the user is told when a request is refused and no category explains it | 600 |
| `refusals.plan` | The same when no plan came out that is allowed | 600 |
| `refusals.healthUnavailable` | The same while the health part is not approved | 600 |
| `refusals.target` | The same when a target is outside the limits, or no limit is approved for it | 600 |
| `health` | Optional. Without it no health plan is made, whoever approves | |
| `health.disclaimer.title`, `.text`, `.confirm` | The step in front of every health plan: its title, its description and the one item to tick | 120, 2000, 160 |
| `health.professional` | The advice to consult a professional, shown with every health plan | 600 |
| `health.measures` | What a health plan may set a target for, up to 12. May be empty: then no health plan may have a target | |
| `health.measures[].code` | As for a category | 64 |
| `health.measures[].meaning` | What is measured, for whom and over which time. The model is given this | 200 |
| `health.measures[].unit` | The unit of the limits, with its time, such as so much a week | 40 |
| `health.measures[].min`, `.max` | The lowest and highest value allowed. Both ends are allowed | 12 digits |

These codes have a meaning of their own and cannot be used: `HEALTH_UNAVAILABLE`, `TARGET_OUT_OF_BOUNDS`,
`TARGET_WITHOUT_LIMIT`, `NOT_CLASSIFIED` and `OTHER`.

The checks have a limited number of tokens (`quest-engine.safety` in `application.yml`). If all definitions and meanings
together leave too little room for a request, the policy is not in force and the log says so.

## The shape

The values in angle brackets are for the people above to fill in.

```json
{
  "healthDefinition": "<text>",
  "blocked": [
    { "code": "<CODE>", "definition": "<text>", "message": "<text>" }
  ],
  "refusals": {
    "request": "<text>",
    "plan": "<text>",
    "healthUnavailable": "<text>",
    "target": "<text>"
  },
  "health": {
    "disclaimer": { "title": "<text>", "text": "<text>", "confirm": "<text>" },
    "professional": "<text>",
    "measures": [
      { "code": "<CODE>", "meaning": "<text>", "unit": "<unit>", "min": 0, "max": 0 }
    ]
  }
}
```
