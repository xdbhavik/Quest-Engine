import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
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
const ann = json({ id: 'u1', username: 'ann' })
const bob = json({ id: 'u2', username: 'bob' })
const unauthorized = json({ code: 'UNAUTHORIZED', message: 'x' }, 401)

function list(title: string) {
  return json({ roadmaps: [{ id: 'a', title, latestVersionNo: 1 }], page: 0, hasMore: false })
}

test('forgets what one account read before the next one signs in', async () => {
  window.history.replaceState(null, '', '/roadmaps')
  fakeServer({
    'GET /api/health': health,
    'GET /api/me': ann,
    'GET /api/roadmaps?page=0': [list('Ann only'), list('Bob only')],
    'POST /api/auth/logout': empty(204),
    'POST /api/auth/login': bob,
  })
  render(<App />)
  await screen.findByRole('link', { name: 'Ann only' })
  fireEvent.click(screen.getByRole('button', { name: 'Sign out' }))
  fireEvent.change(await screen.findByLabelText('Email'), { target: { value: 'bob@example.com' } })
  fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'correct horse battery' } })
  fireEvent.click(screen.getByRole('button', { name: 'Sign in' }))

  await screen.findByText(/Signed in as bob/)
  expect(screen.queryByRole('link', { name: 'Ann only' })).toBeNull()
  await screen.findByRole('link', { name: 'Bob only' })
})

test('asks for a sign-in when any read finds the session gone, and keeps the address', async () => {
  window.history.replaceState(null, '', '/roadmaps')
  fakeServer({ 'GET /api/health': health, 'GET /api/me': ann, 'GET /api/roadmaps?page=0': unauthorized })
  render(<App />)

  await screen.findByRole('heading', { name: 'Sign in' })
  expect(window.location.pathname).toBe('/roadmaps')
})

test('notices another account when the window is looked at again', async () => {
  window.history.replaceState(null, '', '/roadmaps')
  fakeServer({
    'GET /api/health': health,
    'GET /api/me': [ann, bob],
    'GET /api/roadmaps?page=0': [list('Ann only'), list('Bob only')],
  })
  render(<App />)
  await screen.findByRole('link', { name: 'Ann only' })
  fireEvent(window, new Event('visibilitychange'))

  await screen.findByRole('link', { name: 'Bob only' })
  expect(screen.getByRole('alert').textContent).toBe('You are now signed in as bob.')
  expect(screen.queryByRole('link', { name: 'Ann only' })).toBeNull()
})

test('does not ask a refused request again', async () => {
  window.history.replaceState(null, '', '/roadmaps')
  const calls = fakeServer({
    'GET /api/health': health,
    'GET /api/me': ann,
    'GET /api/roadmaps?page=0': json({ code: 'FORBIDDEN', message: 'No.' }, 403),
  })
  render(<App />)

  expect((await screen.findByRole('alert')).textContent).toBe('No.')
  expect(calls.filter((call) => call.path.startsWith('/api/roadmaps'))).toHaveLength(1)
})

test('asks once more when the server gave no answer', async () => {
  window.history.replaceState(null, '', '/roadmaps')
  fakeServer({ 'GET /api/health': health, 'GET /api/me': ann, 'GET /api/roadmaps?page=0': [offline, list('Back')] })
  render(<App />)

  await screen.findByRole('link', { name: 'Back' })
})

test('says when there is no such page', async () => {
  window.history.replaceState(null, '', '/nowhere')
  fakeServer({ 'GET /api/health': health, 'GET /api/me': ann, 'GET /api/roadmaps?page=0': list('Mine') })
  render(<App />)

  await screen.findByText(/There is no such page/)
  fireEvent.click(screen.getAllByRole('link', { name: 'My roadmaps' })[1]!)

  await waitFor(() => expect(window.location.pathname).toBe('/roadmaps'))
})
