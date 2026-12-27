import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from './App'
import { fakeServer, json, offline, signedInAs } from './testServer'

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token'
  window.history.replaceState(null, '', '/roadmaps')
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

const health = json({ status: 'UP' })
const ann = json({ id: 'u1', username: 'ann' })
const bob = json({ id: 'u2', username: 'bob' })

const list = (title: string, hasMore = false, page = 0) => ({
  roadmaps: [{ id: title, title, latestVersionNo: 1 }],
  page,
  hasMore,
})

/** Records every roadmap title that is ever on the page, however briefly. */
function watch() {
  const seen = new Set<string>()
  new MutationObserver(() => {
    for (const link of document.querySelectorAll('li a')) seen.add(link.textContent!)
  }).observe(document.body, { childList: true, subtree: true, characterData: true })
  return seen
}

test('never shows the roadmaps of an account that signed in beside this window', async () => {
  const seen = watch()
  // Bob signs in after the first page is read. Nothing tells this window.
  fakeServer({
    'GET /api/health': health,
    'GET /api/me': [ann, bob],
    'GET /api/roadmaps?page=0': [signedInAs('u1', list('Ann one', true)), signedInAs('u2', list('Bob one'))],
    'GET /api/roadmaps?page=1': signedInAs('u2', list('Bob two', false, 1)),
  })
  render(<App />)
  fireEvent.click(await screen.findByRole('button', { name: 'Older' }))

  // Whatever comes next, it must not be what the server holds for Bob under Ann's page.
  await screen.findByRole('link', { name: /^Bob/ })
  expect(seen).not.toContain('Bob two')
  expect(screen.getByRole('alert').textContent).toBe('You are now signed in as bob.')
  expect(screen.getByText(/Signed in as bob/)).toBeTruthy()
})

test('shows nothing of either account when the new one cannot be read', async () => {
  const seen = watch()
  fakeServer({
    'GET /api/health': health,
    'GET /api/me': [ann, offline],
    'GET /api/roadmaps?page=0': [signedInAs('u1', list('Ann one')), signedInAs('u2', list('Bob one'))],
  })
  render(<App />)
  await screen.findByRole('link', { name: 'Ann one' })
  fireEvent(window, new Event('visibilitychange'))

  await waitFor(() => expect(screen.queryByRole('link', { name: 'Ann one' })).toBeNull(), { timeout: 2000 })
  expect(seen).not.toContain('Bob one')
  await waitFor(() => expect(screen.getByRole('alert').textContent).toMatch(/server is unavailable/))
  expect(screen.queryByRole('link', { name: 'Ann one' })).toBeNull()
})

test('reads who is signed in again when the window gets the focus', async () => {
  fakeServer({
    'GET /api/health': health,
    'GET /api/me': [ann, bob],
    'GET /api/roadmaps?page=0': [signedInAs('u1', list('Ann one')), signedInAs('u2', list('Bob one'))],
  })
  render(<App />)
  await screen.findByRole('link', { name: 'Ann one' })
  fireEvent.focus(window)

  await screen.findByRole('link', { name: 'Bob one' })
  expect(screen.queryByRole('link', { name: 'Ann one' })).toBeNull()
})
