import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { act } from 'react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from './App'
import { roadmapDetail } from './editor/testData'
import { empty, fakeServer, json } from './testServer'

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token'
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

const health = json({ status: 'UP' })
const ann = { id: 'u1', username: 'ann', xp: { total: 0, level: 1 } }
const visitor = json({ code: 'UNAUTHORIZED', message: 'x' }, 401)
const nothing = {
  'GET /api/me/daily': json({ items: [], emptyReason: null }),
  'GET /api/enrollments?page=0': json({ enrollments: [], page: 0, hasMore: false }),
}

/** An answer that waits until it is released. */
function held(answer: ReturnType<typeof json>) {
  let release: () => void = () => {}
  const waiting = new Promise<void>((resolve) => (release = resolve))
  return {
    answer: async () => {
      await waiting
      return answer()
    },
    arrive: () =>
      act(async () => {
        release()
        await new Promise((resolve) => setTimeout(resolve, 20))
      }),
  }
}

test('a late answer about who is signed in does not undo a sign-in', async () => {
  const late = held(visitor)
  const calls = fakeServer({
    'GET /api/health': health,
    'GET /api/me': [visitor, late.answer],
    'POST /api/auth/login': json(ann),
    ...nothing,
  })
  render(<App />)
  await screen.findByRole('heading', { name: 'Sign in' })
  fireEvent(window, new Event('visibilitychange'))
  await waitFor(() => expect(calls.filter((call) => call.path === '/api/me')).toHaveLength(2))
  fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'ann@example.com' } })
  fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'correct horse battery' } })
  fireEvent.click(screen.getByRole('button', { name: 'Sign in' }))
  await screen.findByText(/Signed in as ann/)
  await late.arrive()

  expect(screen.queryByRole('heading', { name: 'Sign in' })).toBeNull()
  expect(screen.getByText(/Signed in as ann/)).toBeTruthy()
})

test('a late answer about who is signed in does not undo a sign-out', async () => {
  const late = held(json(ann))
  const calls = fakeServer({
    'GET /api/health': health,
    'GET /api/me': [json(ann), late.answer],
    'POST /api/auth/logout': empty(204),
    ...nothing,
  })
  render(<App />)
  await screen.findByText(/Signed in as ann/)
  fireEvent(window, new Event('visibilitychange'))
  await waitFor(() => expect(calls.filter((call) => call.path === '/api/me')).toHaveLength(2))
  fireEvent.click(screen.getByRole('button', { name: 'Sign out' }))
  await screen.findByRole('heading', { name: 'Sign in' })
  await late.arrive()

  expect(screen.getByRole('heading', { name: 'Sign in' })).toBeTruthy()
  expect(screen.queryByText(/Signed in as/)).toBeNull()
})

test('a saved budget that arrives after another account was read does not bring the first one back', async () => {
  window.history.replaceState(null, '', '/roadmaps/aaaa/enroll')
  const account = { ...ann, dailyBudgetMinutes: 60 }
  const bob = { ...account, id: 'u2', username: 'bob' }
  const late = held(json({ ...account, dailyBudgetMinutes: 90 }))
  const calls = fakeServer({
    'GET /api/health': health,
    'GET /api/me': [json(account), json(account), json(bob)],
    'GET /api/roadmaps/aaaa': json(roadmapDetail()),
    'PATCH /api/me': late.answer,
    'POST /api/roadmaps/aaaa/enroll': json({ code: 'CONFLICT', message: 'Stop here.' }, 409),
  })
  render(<App />)
  fireEvent.change(await screen.findByLabelText(/across all your quests/), { target: { value: '90' } })
  fireEvent.click(screen.getByRole('button', { name: 'Start this quest' }))
  await waitFor(() => expect(calls.some((call) => call.method === 'PATCH')).toBe(true))
  fireEvent.focus(window)
  await screen.findByText(/Signed in as bob/)
  await late.arrive()

  expect(screen.getByText(/Signed in as bob/)).toBeTruthy()
  window.history.replaceState(null, '', '/')
})
