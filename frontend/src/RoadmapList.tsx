import { useEffect, useState, type FormEvent } from 'react'
import { ApiFailure, describe, request, type Me, type RoadmapList as Page, type RoadmapSummary } from './api'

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
  const [list, setList] = useState<Page>()
  const [error, setError] = useState('')
  const [title, setTitle] = useState('')
  const [goalText, setGoalText] = useState('')
  const [busy, setBusy] = useState(false)

  function fail(failure: unknown) {
    if (failure instanceof ApiFailure && failure.status === 401) onSignedOut()
    else setError(describe(failure))
  }

  useEffect(() => {
    const controller = new AbortController()
    setList(undefined)
    setError('')
    request<Page>('GET', `/api/roadmaps?page=${page}`, undefined, controller.signal)
      .then(setList)
      .catch((failure) => {
        if (!controller.signal.aborted) fail(failure)
      })
    return () => controller.abort()
  }, [page])

  async function create(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError('')
    try {
      const who = await request<Me>('GET', '/api/me')
      if (who.id !== me.id) return onUserChanged(who)
      const created = await request<RoadmapSummary>('POST', '/api/roadmaps', { title, goalText })
      open(`/roadmaps/${created.id}`)
    } catch (failure) {
      fail(failure)
      setBusy(false)
    }
  }

  return (
    <>
      <h2>My roadmaps</h2>
      {error && <p role="alert">{error}</p>}
      {!list && !error && <p>Loading your roadmaps…</p>}
      {list && list.roadmaps.length === 0 && <p>No roadmaps here yet.</p>}
      {list && list.roadmaps.length > 0 && (
        <ul>
          {list.roadmaps.map((roadmap) => (
            <li key={roadmap.id}>
              <a href={`/roadmaps/${roadmap.id}`}>{roadmap.title}</a>{' '}
              {roadmap.latestVersionNo === null ? '(not saved yet)' : `(version ${roadmap.latestVersionNo})`}
            </li>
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
