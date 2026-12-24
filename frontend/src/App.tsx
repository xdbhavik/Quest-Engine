import { useEffect, useState } from 'react'

type Health = 'checking' | 'up' | 'down'

const messages: Record<Health, string> = {
  checking: 'Checking the server…',
  up: 'The server is running.',
  down: 'The server is unavailable.',
}

/** Placeholder page. Package 1.11 replaces it with the app shell. */
export function App() {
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
    <main>
      <h1>Quest Engine</h1>
      <p role="status">{messages[health]}</p>
    </main>
  )
}
