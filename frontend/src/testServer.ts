import { afterEach, vi } from 'vitest'

export interface Call {
  method: string
  path: string
  headers: Record<string, string>
  body: unknown
}

type Answer = (headers?: Record<string, string>) => Response | Promise<Response>

export function json(body: unknown, status = 200): Answer {
  return () => Response.json(body, { status })
}

export function empty(status: number): Answer {
  return () => new Response(null, { status })
}

/** What the server answers while the cookie is this account's: a call made for another account is refused. */
export function signedInAs(id: string, body: unknown): Answer {
  return (headers) => {
    const asked = headers?.['X-Account-Id']
    if (asked === undefined || asked === id) return Response.json(body)
    return Response.json({ code: 'ACCOUNT_CHANGED', message: 'Another account is signed in.' }, { status: 409 })
  }
}

export const offline: Answer = () => Promise.reject(new TypeError('Failed to fetch'))

const unrouted: string[] = []

/** The code under test treats a thrown call as the server being down, so a missing route has to be reported apart. */
export function checkRouted() {
  const missed = unrouted.splice(0)
  if (missed.length > 0) throw new Error(`No route for ${missed.join(', ')}`)
}

afterEach(checkRouted)

/**
 * Stands in for the server in component tests. Each route is named "METHOD /path" and answers its calls in order, the
 * last answer repeating. A call with no route fails the test that made it.
 */
export function fakeServer(routes: Record<string, Answer | Answer[]>) {
  const calls: Call[] = []
  const used = new Map<string, number>()
  vi.stubGlobal(
    'fetch',
    vi.fn(async (path: string, init: RequestInit = {}) => {
      const method = init.method ?? 'GET'
      const name = `${method} ${path}`
      const headers = (init.headers ?? {}) as Record<string, string>
      calls.push({
        method,
        path,
        headers,
        body: typeof init.body === 'string' ? JSON.parse(init.body) : undefined,
      })
      const route = routes[name]
      if (!route) {
        unrouted.push(name)
        throw new Error(`No route for ${name}`)
      }
      const answers = Array.isArray(route) ? route : [route]
      const index = used.get(name) ?? 0
      used.set(name, index + 1)
      return answers[Math.min(index, answers.length - 1)]!(headers)
    }),
  )
  return calls
}
