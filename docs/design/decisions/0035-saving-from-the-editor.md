# 0035. A save that fails keeps the draft

## Context

An unsaved draft lives only in the open tab, and a save can be refused or lost in several ways.

## Decision

- Editing is locked while a save is on its way. A failed save never changes the draft.
- Refusals are placed on nodes, by `nodeKeys` for graph failures and by field path for invalid fields, with an icon and
  words as well as color.
- On 409 the user chooses. **Keep mine** fetches the latest version, sends keys it does not have as new ones, and saves
  over it. **Load theirs** discards the draft after confirmation. Nothing is merged.
- On 401 the user signs in above the editor. Only the account that opened it may continue.
- The browser warns before leaving, and signing out asks, only while the draft differs from what the server holds.
- A half-finished roadmap that the gates refuse cannot be saved.

## Consequences

**Keep mine** replaces the other changes in the latest version. They remain stored as an older version, but no endpoint
brings them back. Closing the browser without saving loses the draft.

## Source

Implementation plan 1.6.5, 1.6.7, C10; [0026](0026-draft-save.md).
