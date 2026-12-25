# Curated catalog

The catalog's roadmaps ship inside the app, from `backend/app/src/main/resources/catalog/<template>/`. The app loads
them when it starts. [templates.md](../content/templates.md) describes the files. No screen or endpoint manages the
catalog.

## Approve a version

A version is loaded only with an approval of exactly its content. The person who approves it is the content reviewer:

1. Read the template and open every link in it.
2. Run `scripts/content/approve.sh <template> <version> "<handle>"`. Use a handle, not an email address: the file is
   committed.
3. Commit `v<version>.approval.json`, rebuild and redeploy.
4. Check the log for `Loaded catalog template`, and `GET /api/catalog` for the goal.

`scripts/ci/check-catalog.sh` compares a running local stack with what is approved.

## When a template does not load

Startup carries on, the version loaded before stays current, and the log has an `ERROR` line naming the file and the
reason. A version that only lacks an approval is logged at `INFO`.

| Reason | What to do |
| --- | --- |
| Changed after it was approved | If it has never been loaded anywhere, review it again, delete the approval file and approve it |
| Changed after it was loaded | Put the loaded content back. Make the change in the next version |
| A version is missing | Restore the file. Versions are numbered from 1 without gaps |
| Another template has its goal or an alias | Change the name, in a new approval of that version |

A database failure while loading stops startup.

## Retire or restore an entry

Retiring hides the goal from the catalog and makes its roadmap unreadable through `GET /api/roadmaps/{id}`. Nothing is
deleted, and later versions of the template still load without listing it again.

```sql
UPDATE catalog_entries SET active = false, updated_at = now() WHERE template_key = 'template-name';
```

Set it back to `true` to restore it. Do not delete the roadmap or remove the folder to retire an entry: a removed folder
leaves the entry listed.
