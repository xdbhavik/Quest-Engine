import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState, type FormEvent } from 'react'
import { ApiFailure, describe, request, requestAs, type Me, type RoadmapList as Page, type RoadmapSummary } from './api'
import { Link } from './router'
import { useLive } from './useLive'

interface Props {
  /** Who this list is shown to. */
  me: Me
  /** Called when another account has signed in since, for example in another tab. */
  onUserChanged: (who: Me) => void
  onSignedOut: () => void
  open?: (path: string) => void
}

export function RoadmapList({ me, onUserChanged, onSignedOut, open = (path) => window.location.assign(path) }: Props) {
  const [page, setPage] = useState(0)
  const [createError, setError] = useState('')
  const [title, setTitle] = useState('')
  const [goalText, setGoalText] = useState('')
  const [busy, setBusy] = useState(false)
  const found = useQuery({
    queryKey: [me.id, 'roadmaps', page],
    queryFn: ({ signal }) => requestAs<Page>(me.id, 'GET', `/api/roadmaps?page=${page}`, undefined, signal),
  })
  const list = found.data
  const client = useQueryClient()
  const live = useLive()
  const heading = useRef<HTMLHeadingElement>(null)

  /** Renaming and deleting show elsewhere too, so everything read for this account is read again. */
  const changed = () => client.invalidateQueries({ queryKey: [me.id] })

  async function deleted() {
    // The list closes up, so the focus moves to its heading rather than being lost with the button.
    heading.current?.focus()
    if (list?.roadmaps.length === 1 && page > 0) setPage(page - 1)
    await changed()
  }
  const error = createError || (found.isError ? describe(found.error) : '')

  function fail(failure: unknown) {
    if (failure instanceof ApiFailure && failure.status === 401) onSignedOut()
    else setError(describe(failure))
  }

  async function create(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError('')
    try {
      const who = await request<Me>('GET', '/api/me')
      if (!live()) return
      if (who.id !== me.id) return onUserChanged(who)
      const created = await requestAs<RoadmapSummary>(me.id, 'POST', '/api/roadmaps', { title, goalText })
      if (live()) open(`/roadmaps/${created.id}`)
    } catch (failure) {
      fail(failure)
      setBusy(false)
    }
  }

  return (
    <>
      <h2 ref={heading} tabIndex={-1}>
        My roadmaps
      </h2>
      {error && <p role="alert">{error}</p>}
      {!list && !error && <p>Loading your roadmaps…</p>}
      {list && list.roadmaps.length === 0 && <p>No roadmaps here yet.</p>}
      {list && list.roadmaps.length > 0 && (
        <ul>
          {list.roadmaps.map((roadmap) => (
            <RoadmapRow
              key={roadmap.id}
              userId={me.id}
              roadmap={roadmap}
              onRenamed={changed}
              onDeleted={deleted}
              onSignedOut={onSignedOut}
            />
          ))}
        </ul>
      )}
      {page > 0 && (
        <button type="button" onClick={() => setPage(page - 1)}>
          Newer
        </button>
      )}
      {list?.hasMore && (
        <button type="button" onClick={() => setPage(page + 1)}>
          Older
        </button>
      )}
      <form onSubmit={create} aria-labelledby="create-heading">
        <h3 id="create-heading">New roadmap</h3>
        <label>
          Title
          <input required maxLength={120} value={title} onChange={(e) => setTitle(e.target.value)} />
        </label>
        <label>
          Goal (optional)
          <textarea maxLength={2000} value={goalText} onChange={(e) => setGoalText(e.target.value)} />
        </label>
        <button type="submit" disabled={busy}>
          Create
        </button>
      </form>
    </>
  )
}

interface RowProps {
  userId: string
  roadmap: RoadmapSummary
  onRenamed: () => Promise<unknown>
  onDeleted: () => Promise<unknown>
  onSignedOut: () => void
}

function RoadmapRow({ userId, roadmap, onRenamed, onDeleted, onSignedOut }: RowProps) {
  /** What is being typed while renaming, or null if not renaming. */
  const [draft, setDraft] = useState<{ title: string; goalText: string } | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const renameButton = useRef<HTMLButtonElement>(null)
  const wasRenaming = useRef(false)
  const path = `/api/roadmaps/${encodeURIComponent(roadmap.id)}`

  // Closing the form gives the focus back to the button that opened it.
  useEffect(() => {
    if (wasRenaming.current && !draft) renameButton.current?.focus()
    wasRenaming.current = draft !== null
  }, [draft === null])

  async function send(change: () => Promise<void>) {
    setBusy(true)
    setError('')
    try {
      await change()
    } catch (failure) {
      if (failure instanceof ApiFailure && failure.status === 401) return onSignedOut()
      setError(describe(failure))
    }
    setBusy(false)
  }

  function rename(event: FormEvent) {
    event.preventDefault()
    void send(async () => {
      await requestAs(userId, 'PATCH', path, draft)
      await onRenamed()
      setDraft(null)
    })
  }

  function remove() {
    const question = `Delete "${roadmap.title}"? It cannot be brought back. Quests already started on it stay.`
    if (!window.confirm(question)) return
    void send(async () => {
      await requestAs(userId, 'DELETE', path)
      await onDeleted()
    })
  }

  return (
    <li>
      <a href={`/roadmaps/${roadmap.id}`}>{roadmap.title}</a>{' '}
      {roadmap.latestVersionNo === null ? '(not saved yet)' : `(version ${roadmap.latestVersionNo})`}{' '}
      {!draft && (
        <>
          {roadmap.latestVersionNo !== null && (
            <>
              <Link href={`/roadmaps/${roadmap.id}/enroll`} aria-label={`Start ${roadmap.title}`}>
                Start
              </Link>{' '}
            </>
          )}
          <button
            type="button"
            ref={renameButton}
            disabled={busy}
            aria-label={`Rename ${roadmap.title}`}
            onClick={() => setDraft({ title: roadmap.title, goalText: roadmap.goalText ?? '' })}
          >
            Rename
          </button>
          <button type="button" disabled={busy} aria-label={`Delete ${roadmap.title}`} onClick={remove}>
            Delete
          </button>
        </>
      )}
      {draft && (
        <form onSubmit={rename} aria-label={`Rename ${roadmap.title}`}>
          <label>
            New title
            <input
              required
              autoFocus
              maxLength={120}
              value={draft.title}
              onChange={(e) => setDraft({ ...draft, title: e.target.value })}
            />
          </label>
          <label>
            New goal (optional)
            <textarea
              maxLength={2000}
              value={draft.goalText}
              onChange={(e) => setDraft({ ...draft, goalText: e.target.value })}
            />
          </label>
          <button type="submit" disabled={busy}>
            Save name
          </button>
          <button type="button" disabled={busy} onClick={() => (setDraft(null), setError(''))}>
            Cancel
          </button>
        </form>
      )}
      {error && <p role="alert">{error}</p>}
    </li>
  )
}
