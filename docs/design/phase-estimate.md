# Estimate inputs for Phases 2 to 4

Task 1.12.7. It sizes the remaining work in tasks and lists what it depends on, from
[the implementation plan](../implementation-plan.md). §14 of [the project plan](../project-plan.pdf) says: "Estimate
each phase against team capacity after the Phase 1 slice."

**It gives no dates, durations or team-weeks.** Team capacity has not been measured. Phase 1 was built by agents, so the
times of its commits measure no team's speed. 1.12.7 therefore stays open until the inputs below are filled in.

## Task counts

Updated 2026-12-29 for islands and trees (decision 0050), and 2.11 recounted with 2.11.6. Package 2.4b and tasks 2.11.7
and 4.7.8 are added on the 2.4 branch and are not counted here.

A count of the task IDs in the plan. Tasks differ widely in size, so a count is not an effort.

| Phase 2 package | Tasks | Needs first |
| --- | --- | --- |
| 2.1 Job infrastructure | 6 | Phase 1 gate |
| 2.2 Goal matching and shared cache | 12 | 1.5 catalog, 2.1 |
| 2.3 Allowance and accounting | 6 | 2.1 |
| 2.4 Generation worker | 8 | 2.1, 2.3, 1.3 validator, a model provider |
| 2.5 Safety review | 5 | 2.4 |
| 2.6 Preview and acceptance | 5 | 1.7 enrollment, 2.1, 2.4, 2.5 |
| 2.7 Node expansion | 3 | 1.4 draft save, 2.3, 2.4, 2.6 |
| 2.8 Streaks and freezes | 11 | 1.8 activity log, 1.9 XP; 2.8.5 applies pauses from 2.9 |
| 2.9 Rest Mode | 5 | 1.7, 1.10 |
| 2.10 Achievements and notifications | 6 | 1.8, a badge catalog |
| 2.9b Island core | 6 | None |
| 2.9c Skills and islands | 5 | 1.2, 1.5, 1.7, 2.6, 2.9b |
| 2.9d Trees and growth | 5 | 1.7, 1.8, 2.9b, 2.9c |
| 2.9e Tree deadlines | 6 | 2.8, 2.9, 2.9d |
| 2.11 Frontend | 8 | 1.11, the APIs of 2.1 to 2.10 |
| 2.12 Observability | 2 | 2.1, 2.3, 2.8, an alerting host |
| 2.13 Exit gate | 8 | 2.1 to 2.12 |
| **Phase 2 total** | **107** | |

| Phase 3 package | Tasks | Needs first |
| --- | --- | --- |
| 3.1 Re-plan proposals | 8 | Phase 2 gate (jobs, allowance, safety), stable keys, progress revision |
| 3.2 Preview and diff | 4 | 3.1 |
| 3.3 Accept and reject | 6 | 3.1, 3.2 |
| 3.4 Template migration | 5 | 3.1 to 3.3, 1.5 |
| 3.5 Rollback | 6 | 3.3 |
| 3.6 Reminder dispatcher | 8 | 1.10 queue, 2.8, 2.9, 2.10 |
| 3.7 Web Push | 6 | 3.6, a secret store |
| 3.8 Email | 5 | 3.6, a mail domain |
| 3.9 Frontend and monitoring | 6 | 3.1 to 3.8 |
| 3.10 Exit gate | 5 | 3.1 to 3.9 |
| **Phase 3 total** | **59** | |

| Phase 4 package | Tasks | Needs first |
| --- | --- | --- |
| 4.1 Sharing and visibility | 5 | Phase 3 gate, 1.4 |
| 4.2 Discovery | 4 | 4.1 |
| 4.3 Forking | 5 | 4.1, 2.10 |
| 4.4 Public profiles | 4 | 4.1, 2.10 achievements |
| 4.5 Moderation | 4 | 4.1, 4.2 |
| 4.6 Exports, badges and themes | 6 | 4.1, 1.11, 2.8 |
| 4.7 Privacy and data rights | 9 | All stores exist (Phases 1 to 3, 4.1 to 4.6) |
| 4.8 Security hardening | 7 | 4.1 to 4.7 |
| 4.9 Performance, accessibility and operations | 5 | 4.1 to 4.6, staging |
| 4.10 Launch decisions | 5 | Cost data from 2.3 onward |
| 4.11 Exit gate | 5 | 4.1 to 4.10 |
| 4.12 Final frontend (blocked) | 10 | The models and design details from the user |
| 4.13 Final frontend gate | 5 | 4.12 |
| **Phase 4 total** | **74** | |

Each phase opens only after the previous gate passes. The plan finishes 4.1 to 4.6 before the hardening and launch
packages. Product's template writing and, from Phase 2, pricing measurement run alongside engineering.

## Open Phase 1 gate blockers

| Blocker | Holds open | Needed |
| --- | --- | --- |
| Approved curated template | 1.12.1, 1.12.5 | A first goal, its template and a reviewer's approval. The curated browser test skips without one; the two-learner test uses a made-up template, which does not pass release test 1 |
| Mid-range laptop | 1.12.6 render | A reference laptop. The 4x processor throttle in the browser test is a proxy |
| Team capacity | 1.12.7 | The inputs below |
| CI | All of 1.12, and definition of done | Approval to push; CI has not run the unpushed commits |
| Staging | Definition of done for every task | A chosen host, managed PostgreSQL and a deploy. API timings so far are from a local machine, one request at a time |

## External blockers for later phases

| Needed | For |
| --- | --- |
| Model provider, supported models, API key and spend limit (C15) | 2.4, and so 2.5 to 2.7, 3.1.4 |
| Qualified reviewer for health bounds and wording | 2.5.5 |
| Product's badge catalog | 2.10.1 |
| Representative goal set | 2.13.5 |
| Hosting, Prometheus and alert delivery | 1.9.5, 2.12, 3.9.5 |
| Secret store and VAPID keys | 3.7.1 |
| Mail provider, domain with SPF, DKIM and DMARC, sender's physical address | 3.8 |
| Named moderators and a response target | 4.5.4 |
| Legal counsel, regions, age groups, provider data terms | 4.7, 4.10 |
| Independent security review | 4.8.6 |
| Spring Boot 3.5 support purchase, or a 4.x upgrade (C1) | 4.8.7 |

## Risks to the estimate

| Risk | Effect |
| --- | --- |
| [Decision 0031](decisions/0031-shared-generation-cache.md), a shared cache, overrides the project plan and adds tasks 2.2.6 to 2.2.12 | More work in 2.2; policy text needs a person (2.2.8) |
| Generated plans fail validation or safety review too often (§15) | The 95% target of 2.13.5 may need repeated prompt and policy work |
| Model cost (§15) | Limits or model choice may change after 2.3 measures it |
| Concurrency and time rules (2.8, 3.3, 3.5) | Daylight saving, replay and revision cases tend to need rework |
| A Spring 4.x upgrade | Every gate is rerun (4.8.7) |
| Streaks feel punishing, XP gaming, content abuse (§15) | Rules may change after user feedback |
| Draft save has no rate limit and some inputs cost seconds of CPU ([progress](../progress.md), 1.4) | Extra work before public exposure |
| Later review or CI findings in Phase 1 | Some fixes were not re-reviewed, and recent commits have not run in CI |

## Formula

Fill the blanks from the team that will do the work. Do not take them from Phase 1.

| Input | Meaning | Value |
| --- | --- | --- |
| `m` | People on the team, with their skills | |
| `h_i` | Weekly hours person `i` gives this project | |
| `f` | Share of those hours that goes to task work (0 to 1) | |
| `e_p` | Hours per task in package `p`, estimated by the team or measured on a first package | |
| `r` | Allowance for review, rework and integration (0 or more) | |
| `w_p` | Waiting on an external blocker that no other work can fill | |

For package `p` with `n_p` tasks:

```
effort_p      = n_p × e_p × (1 + r)                  (hours)
capacity      = f × (h_1 + h_2 + … + h_m)            (hours per week)
elapsed_phase = sum of effort_p / capacity + sum of w_p
```

`elapsed_phase` assumes work can be shared freely. Check it against the longest chain in the "Needs first" columns,
which more people do not shorten, and against skills only one person has. After each package, replace `e_p` and `f`
with measured values.
