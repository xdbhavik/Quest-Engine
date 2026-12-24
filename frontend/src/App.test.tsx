import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { App } from './App'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

function stubFetch(result: () => Promise<Response>) {
  const fetchMock = vi.fn(result)
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

test('reports a running server', async () => {
  const fetchMock = stubFetch(async () => Response.json({ status: 'UP' }))
  render(<App />)
  expect(screen.getByRole('status').textContent).toBe('Checking the server…')
  await screen.findByText('The server is running.')
  expect(fetchMock).toHaveBeenCalledWith('/api/health', expect.anything())
})

test.each([
  ['an error envelope', async () => Response.json({ code: 'SERVICE_UNAVAILABLE' }, { status: 503 })],
  ['a network failure', async () => Promise.reject(new TypeError('Failed to fetch'))],
  ['a page that is not JSON', async () => new Response('<html></html>')],
])('reports an unavailable server after %s', async (_name, result) => {
  stubFetch(result)
  render(<App />)
  await screen.findByText('The server is unavailable.')
})
