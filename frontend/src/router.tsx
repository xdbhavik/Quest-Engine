import { useSyncExternalStore, type AnchorHTMLAttributes, type MouseEvent } from 'react'

/** The app's URLs. Neither plan names a router, so this is a small one over the History API. */
export type Route =
  | { name: 'home' | 'daily' | 'catalog' | 'roadmaps' | 'missing' }
  | { name: 'editor' | 'enroll' | 'enrollment'; id: string }

const ID = '([0-9a-f-]+)'

const patterns: [RegExp, (id: string) => Route][] = [
  [/^\/$/, () => ({ name: 'home' })],
  [/^\/daily$/, () => ({ name: 'daily' })],
  [/^\/catalog$/, () => ({ name: 'catalog' })],
  [/^\/roadmaps$/, () => ({ name: 'roadmaps' })],
  [new RegExp(`^/roadmaps/${ID}$`, 'i'), (id) => ({ name: 'editor', id })],
  [new RegExp(`^/roadmaps/${ID}/enroll$`, 'i'), (id) => ({ name: 'enroll', id })],
  [new RegExp(`^/enrollments/${ID}$`, 'i'), (id) => ({ name: 'enrollment', id })],
]

export function match(path: string): Route {
  for (const [pattern, route] of patterns) {
    const found = pattern.exec(path)
    if (found) return route(found[1] ?? '')
  }
  return { name: 'missing' }
}

const CHANGED = 'quest-engine:navigated'

function subscribe(changed: () => void) {
  window.addEventListener('popstate', changed)
  window.addEventListener(CHANGED, changed)
  return () => {
    window.removeEventListener('popstate', changed)
    window.removeEventListener(CHANGED, changed)
  }
}

export function usePath(): string {
  return useSyncExternalStore(subscribe, () => window.location.pathname)
}

/**
 * The editor is entered and left by loading the page, so that the browser's own question before unloading keeps
 * covering an unsaved draft, also for Back.
 */
function stays(to: string): boolean {
  return match(window.location.pathname).name !== 'editor' && match(to).name !== 'editor'
}

export function navigate(to: string) {
  if (!stays(to)) return window.location.assign(to)
  window.history.pushState(null, '', to)
  window.dispatchEvent(new Event(CHANGED))
}

export function Link({ href, onClick, ...rest }: AnchorHTMLAttributes<HTMLAnchorElement> & { href: string }) {
  function follow(event: MouseEvent<HTMLAnchorElement>) {
    onClick?.(event)
    // Anything but a plain click is the browser's, such as opening in a new tab.
    const plain = event.button === 0 && !event.metaKey && !event.ctrlKey && !event.shiftKey && !event.altKey
    if (event.defaultPrevented || !plain || !stays(href)) return
    event.preventDefault()
    navigate(href)
  }
  return <a {...rest} href={href} onClick={follow} />
}
