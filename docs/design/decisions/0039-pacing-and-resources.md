# 0039. Pace and resources are worked out on read, and nothing is dropped

## Context

A plan must say when the required work will not fit, and follow the same rules after a change, without model calls.

## Decision

- Daily minutes are the lower of the enrollment's and the account's. Today and the target date both count.
- Work is ordered by graph level, then key. A shortfall is shown with the earliest date that would do and the required
  goals that would each fit alone. A date past the target limit below is not offered. It never blocks enrolling and never removes a node.
- Cost and language are hard limits on resources (`en` takes `en-GB`); level only orders. A node with none is marked
  `NONE_FIT` or `NONE_LISTED` and kept.
- A target date is from today, where the learner is, to 10 years ahead. A placeholder, as is the page size of 50.

**Narrower goal:** the learner sees which goals fit and picks or edits a roadmap. There is no subset enrollment.

## Source

Project plan §4.1; implementation plan 1.7.5 to 1.7.7.
