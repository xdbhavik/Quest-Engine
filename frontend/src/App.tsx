import { QueryClientProvider, useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { Catalog } from './Catalog'
import { DailyPage } from './DailyPage'
import { Dashboard } from './Dashboard'
import { ApiFailure, describe, onAccountChanged, request, type Account, type Me } from './api'
import { RoadmapPage } from './editor/RoadmapPage'
import { EnrollPage } from './enroll/EnrollPage'
import { createQueryClient, fetchMe, forgetOthers, meKey, setMe, signedOut } from './queries'
import { EnrollmentPage } from './quest/EnrollmentPage'
import { RoadmapList } from './RoadmapList'
import { Link, match, usePath, type Route } from './router'
import { SignIn } from './SignIn'
import { useLive } from './useLive'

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

const sections: [string, string][] = [
  ['/', 'Dashboard'],
  ['/daily', 'Daily quest'],
  ['/catalog', 'Catalog'],
  ['/roadmaps', 'My roadmaps'],
]

const titles: Record<Route['name'], string> = {
  home: 'Dashboard',
  daily: 'Daily quest',
  catalog: 'Catalog',
  roadmaps: 'My roadmaps',
  editor: 'Roadmap',
  enroll: 'Start a quest',
  enrollment: 'Quest',
  missing: 'No such page',
}

type Reload = () => void

export function App({ reload = () => window.location.reload() }: { reload?: Reload }) {
  const [client] = useState(() => createQueryClient(signedOut))
  return (
    <QueryClientProvider client={client}>
      <Shell reload={reload} />
    </QueryClientProvider>
  )
}

function Shell({ reload }: { reload: Reload }) {
  const client = useQueryClient()
  const path = usePath()
  const route = match(path)
  const editing = route.name === 'editor'
  // Undefined means it is not known yet, null that nobody is signed in. The editor holds a draft and asks for a new
  // sign-in itself, so nothing is read again behind its back.
  const session = useQuery({
    queryKey: meKey,
    queryFn: ({ signal }) => fetchMe(signal),
    refetchOnMount: false,
    refetchOnWindowFocus: !editing,
    refetchOnReconnect: !editing,
  })
  const me = session.data
  const [error, setError] = useState('')
  const unsaved = useRef(false)
  const account = useRef<string>(undefined)
  /** Counts the changes of who is signed in, so that a late answer can tell it was asked in an earlier session. */
  const sessionNo = useRef(0)
  const main = useRef<HTMLElement>(null)
  const shown = useRef(path)

  // Another account may have signed in, for example in another tab.
  useEffect(() => {
    if (me === undefined) return
    sessionNo.current++
    if (me && account.current && account.current !== me.id) setError(`You are now signed in as ${me.username}.`)
    account.current = me?.id
    forgetOthers(client, me?.id)
  }, [me?.id, me === null])

  // The server refused a call because another account is signed in now: nothing read so far is kept, and who it is is
  // read again. A draft with changes stays, and the editor asks for its sign-in itself.
  useEffect(
    () =>
      onAccountChanged((was) => {
        // Only once: a later refusal of the same account's calls finds it gone already.
        if (unsaved.current || client.getQueryData<Account | null>(meKey)?.id !== was) return
        forgetOthers(client)
        void client.resetQueries({ queryKey: meKey })
      }),
    [],
  )

  // The query cache looks again only when a hidden window is shown, not when one of two side by side is picked up.
  useEffect(() => {
    if (editing) return
    const focused = () => void client.refetchQueries({ queryKey: meKey }, { cancelRefetch: false })
    window.addEventListener('focus', focused)
    return () => window.removeEventListener('focus', focused)
  }, [editing])

  // A new page is announced by moving the focus to it, as a page load would.
  useEffect(() => {
    document.title = `${titles[route.name]} - Quest Engine`
    if (shown.current === path) return
    shown.current = path
    setError('')
    main.current?.focus()
  }, [path])

  // Back can restore this page as it was left, with another session's data on it or a button still disabled.
  useEffect(() => {
    const restored = (event: PageTransitionEvent) => {
      if (event.persisted) reload()
    }
    window.addEventListener('pageshow', restored)
    return () => window.removeEventListener('pageshow', restored)
  }, [])

  async function signedIn(who: Me) {
    setError('')
    await setMe(client, who as Account)
  }

  async function signOut() {
    // Signing out stays on the page, so the browser would not ask.
    if (unsaved.current && !window.confirm('You have unsaved changes. Sign out and lose them?')) return
    setError('')
    const began = sessionNo.current
    try {
      await request('POST', '/api/auth/logout')
      if (sessionNo.current === began) await signedOut(client)
    } catch (failure) {
      if (sessionNo.current !== began) return
      if (failure instanceof ApiFailure && failure.status === 401) signedOut(client)
      else setError(describe(failure))
    }
  }

  const failed = me === undefined && session.isError ? describe(session.error) : ''

  return (
    <>
      <header>
        <h1>
          <Link href="/">Quest Engine</Link>
        </h1>
        {me && (
          <>
            <nav aria-label="Main">
              <ul>
                {sections.map(([href, name]) => (
                  <li key={href}>
                    <Link href={href} aria-current={path === href ? 'page' : undefined}>
                      {name}
                    </Link>
                  </li>
                ))}
              </ul>
            </nav>
            <p>
              Signed in as {me.username}{' '}
              <button type="button" onClick={signOut}>
                Sign out
              </button>
            </p>
          </>
        )}
      </header>
      <main ref={main} tabIndex={-1}>
        {(error || failed) && <p role="alert">{error || failed}</p>}
        {me === undefined && !failed && <p>Loading…</p>}
        {me === null && <SignIn onSignedIn={signedIn} />}
        {me && (
          // Keyed by the account and the page, so nothing typed or listed for one is left for the next.
          <Page
            key={`${me.id} ${path}`}
            route={route}
            me={me}
            onUserChanged={(who) => {
              account.current = who.id
              void setMe(client, who as Account)
              setError(`You are now signed in as ${who.username}, so nothing was created.`)
            }}
            onSignedOut={() => signedOut(client)}
            onUnsaved={(value) => (unsaved.current = value)}
          />
        )}
      </main>
      <ServerStatus />
    </>
  )
}

interface PageProps {
  route: Route
  me: Account
  onUserChanged: (who: Me) => void
  onSignedOut: () => void
  onUnsaved: (unsaved: boolean) => void
}

function Page({ route, me, onUnsaved, ...session }: PageProps) {
  // What a page was still waiting for when it was taken down says nothing about the session there is now.
  const live = useLive()
  const onUserChanged = (who: Me) => {
    if (live()) session.onUserChanged(who)
  }
  const onSignedOut = () => {
    if (live()) session.onSignedOut()
  }
  switch (route.name) {
    case 'home':
      return <Dashboard me={me} />
    case 'daily':
      return <DailyPage userId={me.id} />
    case 'catalog':
      return <Catalog userId={me.id} />
    case 'roadmaps':
      return <RoadmapList me={me} onUserChanged={onUserChanged} onSignedOut={onSignedOut} />
    case 'editor':
      return <RoadmapPage id={route.id} me={me} onSignedOut={onSignedOut} onUnsaved={onUnsaved} />
    case 'enroll':
      return <EnrollPage id={route.id} me={me} onUserChanged={onUserChanged} onSignedOut={onSignedOut} />
    case 'enrollment':
      return <EnrollmentPage id={route.id} userId={me.id} onSignedOut={onSignedOut} />
    case 'missing':
      return (
        <p>
          There is no such page. <Link href="/roadmaps">My roadmaps</Link>
        </p>
      )
  }
}
