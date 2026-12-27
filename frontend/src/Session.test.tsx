import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from './App'
import { empty, fakeServer, json, offline } from './testServer'

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token'
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

const health = json({ status: 'UP' })
const none = json({ roadmaps: [], page: 0, hasMore: false })

test('asks a visitor without a session to sign in', async () => {
  fakeServer({ 'GET /api/health': health, 'GET /api/me': json({ code: 'UNAUTHORIZED', message: 'x' }, 401) })
  render(<App />)

  await screen.findByRole('heading', { name: 'Sign in' })
})

test('shows a signed-in user their roadmaps and signs them out', async () => {
  window.history.replaceState(null, '', '/roadmaps')
  const calls = fakeServer({
    'GET /api/health': health,
    'GET /api/me': json({ id: 'u1', username: 'ann' }),
    'GET /api/roadmaps?page=0': none,
    'POST /api/auth/logout': empty(204),
  })
  render(<App />)
  await screen.findByRole('heading', { name: 'My roadmaps' })
  fireEvent.click(screen.getByRole('button', { name: 'Sign out' }))

  await screen.findByRole('heading', { name: 'Sign in' })
  expect(calls.find((c) => c.path === '/api/auth/logout')!.headers['X-XSRF-TOKEN']).toBe('token')
})

test('says when the session cannot be checked', async () => {
  fakeServer({ 'GET /api/health': health, 'GET /api/me': offline })
  render(<App />)

  expect((await screen.findByRole('alert')).textContent).toMatch(/server is unavailable/)
  expect(screen.queryByRole('heading', { name: 'Sign in' })).toBeNull()
})

test('reloads a page the browser restores from its cache, and only then', async () => {
  fakeServer({ 'GET /api/health': health, 'GET /api/me': json({ code: 'UNAUTHORIZED', message: 'x' }, 401) })
  const reload = vi.fn()
  render(<App reload={reload} />)
  await screen.findByRole('heading', { name: 'Sign in' })
  fireEvent(window, new PageTransitionEvent('pageshow', { persisted: false }))
  expect(reload).not.toHaveBeenCalled()
  fireEvent(window, new PageTransitionEvent('pageshow', { persisted: true }))

  expect(reload).toHaveBeenCalledTimes(1)
})

test('creates nothing when another account has signed in elsewhere, and shows that account', async () => {
  window.history.replaceState(null, '', '/roadmaps')
  const calls = fakeServer({
    'GET /api/health': health,
    'GET /api/me': [json({ id: 'u1', username: 'ann' }), json({ id: 'u2', username: 'bob' })],
    'GET /api/roadmaps?page=0': none,
  })
  render(<App />)
  fireEvent.change(await screen.findByLabelText('Title'), { target: { value: 'For ann' } })
  fireEvent.click(screen.getByRole('button', { name: 'Create' }))

  expect((await screen.findByRole('alert')).textContent).toBe('You are now signed in as bob, so nothing was created.')
  expect(screen.getByText(/Signed in as bob/)).toBeTruthy()
  expect(screen.getByLabelText<HTMLInputElement>('Title').value).toBe('')
  expect(calls.filter((c) => c.method === 'POST')).toEqual([])
})
