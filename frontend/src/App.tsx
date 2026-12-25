import { useEffect, useRef, useState } from 'react'
import { ApiFailure, describe, request, type Me } from './api'
import { RoadmapPage } from './editor/RoadmapPage'
import { RoadmapList } from './RoadmapList'
import { SignIn } from './SignIn'

type Health = 'checking' | 'up' | 'down'

const messages: Record<Health, string> = {
  checking: 'Checking the server…',
  up: 'The server is running.',
  down: 'The server is unavailable.',
}

function ServerStatus() {
  const [health, setHealth] = useState<Health>('checking')

  useEffect(() => {
    const controller = new AbortController()
    fetch('/api/health', { signal: controller.signal })
      .then(async (response) => {
        const body: unknown = response.ok ? await response.json() : null
        const isUp = typeof body === 'object' && body !== null && 'status' in body && body.status === 'UP'
        setHealth(isUp ? 'up' : 'down')
      })
      .catch(() => {
        if (!controller.signal.aborted) setHealth('down')
      })
    return () => controller.abort()
  }, [])

  return (
    <footer>
      <p role="status">{messages[health]}</p>
    </footer>
  )
}

/** Null means nobody is signed in, and undefined that it is not known yet. */
type Session = Me | null | undefined

/** Two real URLs and ordinary links. Package 1.11 replaces this with the app shell and a router. */
export function App({ reload = () => window.location.reload() }: { reload?: () => void }) {
  const [me, setMe] = useState<Session>(undefined)
  const [error, setError] = useState('')
  const unsaved = useRef(false)

  useEffect(() => {
    const controller = new AbortController()
    request<Me | undefined>('GET', '/api/me', undefined, controller.signal)
      .then((answer) => {
        if (typeof answer?.username === 'string') setMe(answer)
        else setError('The server gave an answer that could not be read. Reload to try again.')
      })
      .catch((failure) => {
        if (controller.signal.aborted) return
        if (failure instanceof ApiFailure && failure.status === 401) setMe(null)
        else setError(describe(failure))
      })
    return () => controller.abort()
  }, [])

  // Back can restore this page as it was left, with another session's data on it or a button still disabled.
  useEffect(() => {
    const restored = (event: PageTransitionEvent) => {
      if (event.persisted) reload()
    }
    window.addEventListener('pageshow', restored)
    return () => window.removeEventListener('pageshow', restored)
  }, [])

  async function signOut() {
    // Signing out stays on the page, so the browser would not ask.
    if (unsaved.current && !window.confirm('You have unsaved changes. Sign out and lose them?')) return
    setError('')
    try {
      await request('POST', '/api/auth/logout')
      setMe(null)
    } catch (failure) {
      if (failure instanceof ApiFailure && failure.status === 401) setMe(null)
      else setError(describe(failure))
    }
  }

  const path = window.location.pathname
  const roadmapId = /^\/roadmaps\/([0-9a-f-]+)$/i.exec(path)?.[1]

  return (
    <>
      <header>
        <h1>
          <a href="/">Quest Engine</a>
        </h1>
        {me && (
          <p>
            Signed in as {me.username}{' '}
            <button type="button" onClick={signOut}>
              Sign out
            </button>
          </p>
        )}
      </header>
      <main>
        {error && <p role="alert">{error}</p>}
        {me === undefined && !error && <p>Loading…</p>}
        {me === null && <SignIn onSignedIn={setMe} />}
        {me && path === '/' && (
          // Keyed by the account, so nothing typed or listed for one is left for the next.
          <RoadmapList
            key={me.id}
            me={me}
            onUserChanged={(who) => {
              setMe(who)
              setError(`You are now signed in as ${who.username}, so nothing was created.`)
            }}
            onSignedOut={() => setMe(null)}
          />
        )}
        {me && roadmapId && <RoadmapPage
            id={roadmapId}
            me={me}
            onSignedOut={() => setMe(null)}
            onUnsaved={(value) => (unsaved.current = value)}
          />}
        {me && path !== '/' && !roadmapId && <p>There is no such page. <a href="/">My roadmaps</a></p>}
      </main>
      <ServerStatus />
    </>
  )
}
