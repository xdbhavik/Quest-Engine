import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from './App'
import { roadmapDetail } from './editor/testData'
import { empty, fakeServer, json } from './testServer'

// Answers that arrive after the session, or the page, that asked for them has gone.

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token'
  window.history.replaceState(null, '', '/roadmaps')
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
  window.history.replaceState(null, '', '/')
})

const ann = { id: 'u1', username: 'ann', dailyBudgetMinutes: 60, xp: { total: 0, level: 1 } }
const bob = { ...ann, id: 'u2', username: 'bob' }
const health = json({ status: 'UP' })
const list = json({
  roadmaps: [{ id: 'a', title: 'Old', goalText: null, latestVersionNo: 1 }],
  page: 0,
  hasMore: false,
})
const expired = json({ code: 'UNAUTHORIZED', message: 'x' }, 401)

/** An answer held back until `send` is called. */
function held(answer: () => Response | Promise<Response>) {
  let release = () => {}
  const wait = new Promise<void>((done) => (release = done))
  return {
    answer: async () => {
      await wait
      return answer()
    },
    send: async () => {
      release()
      // Lets whatever awaited the answer run to its end.
      await new Promise((done) => setTimeout(done, 20))
    },
  }
}

const press = async (name: string) => fireEvent.click(await screen.findByRole('button', { name }))

async function signIn() {
  fireEvent.change(await screen.findByLabelText('Email'), { target: { value: 'ann@example.com' } })
  fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'secret' } })
  await press('Sign in')
  await screen.findByRole('button', { name: 'Sign out' })
}

test('a slow session read in Create does not undo signing out', async () => {
  const slow = held(json(bob))
  const calls = fakeServer({
    'GET /api/health': health,
    'GET /api/me': [json(ann), slow.answer],
    'GET /api/roadmaps?page=0': list,
    'POST /api/auth/logout': empty(204),
  })
  render(<App />)
  fireEvent.change(await screen.findByLabelText('Title'), { target: { value: 'Learn C++' } })
  await press('Create')
  await press('Sign out')
  await screen.findByRole('heading', { name: 'Sign in' })
  await slow.send()

  expect(screen.getByRole('heading', { name: 'Sign in' })).toBeTruthy()
  expect(screen.queryByText(/signed in as bob/)).toBeNull()
  expect(calls.some((c) => c.path === '/api/roadmaps')).toBe(false)
})

test.each([
  ['a delete', 'DELETE /api/roadmaps/a', ['Delete Old']],
  ['a rename', 'PATCH /api/roadmaps/a', ['Rename Old', 'Save name']],
])('a late 401 from %s does not undo a new sign-in', async (_name, route, presses) => {
  vi.spyOn(window, 'confirm').mockReturnValue(true)
  const slow = held(expired)
  fakeServer({
    'GET /api/health': health,
    'GET /api/me': json(ann),
    'GET /api/roadmaps?page=0': list,
    [route]: slow.answer,
    'POST /api/auth/logout': empty(204),
    'POST /api/auth/login': json(ann),
  })
  render(<App />)
  for (const name of presses) await press(name)
  await press('Sign out')
  await signIn()
  await slow.send()

  expect(screen.getByRole('button', { name: 'Sign out' })).toBeTruthy()
  expect(screen.queryByRole('heading', { name: 'Sign in' })).toBeNull()
})

test('a late answer to signing out does not undo a new sign-in', async () => {
  const slow = held(expired)
  fakeServer({
    'GET /api/health': health,
    'GET /api/me': [json(ann), expired, json(ann)],
    'GET /api/roadmaps?page=0': list,
    'POST /api/auth/logout': slow.answer,
    'POST /api/auth/login': json(ann),
  })
  render(<App />)
  await press('Sign out')
  // The session ends meanwhile, which the next look at it finds.
  fireEvent(window, new Event('focus'))
  await signIn()
  await slow.send()

  await waitFor(() => expect(screen.getByRole('button', { name: 'Sign out' })).toBeTruthy())
  expect(screen.queryByRole('heading', { name: 'Sign in' })).toBeNull()
})

test('a late success does not take the user back from where they have gone', async () => {
  window.history.replaceState(null, '', '/roadmaps/aaaa/enroll')
  const slow = held(json({ id: 'e1' }, 201))
  const calls = fakeServer({
    'GET /api/health': health,
    'GET /api/me': json(ann),
    'GET /api/enrollments/e1': expired,
    'GET /api/roadmaps/aaaa': json(roadmapDetail()),
    'POST /api/roadmaps/aaaa/enroll': slow.answer,
    'GET /api/roadmaps?page=0': list,
  })
  render(<App />)
  await press('Start this quest')
  await waitFor(() => expect(calls.some((c) => c.method === 'POST')).toBe(true))
  fireEvent.click(screen.getByRole('link', { name: 'My roadmaps' }))
  await screen.findByRole('heading', { name: 'My roadmaps' })
  await slow.send()

  expect(window.location.pathname).toBe('/roadmaps')
})

test('a late success in Create does not take the user away from where they have gone', async () => {
  const slow = held(json({ id: 'new-id' }, 201))
  const calls = fakeServer({
    'GET /api/health': health,
    'GET /api/me': json(ann),
    'GET /api/roadmaps?page=0': list,
    'GET /api/me/daily': json({ items: [], emptyReason: 'NO_ELIGIBLE_WORK' }),
    'GET /api/enrollments?page=0': json({ enrollments: [], page: 0, hasMore: false }),
    'POST /api/roadmaps': slow.answer,
  })
  const assign = vi.fn()
  vi.spyOn(window, 'location', 'get').mockReturnValue({ pathname: '/roadmaps', assign } as unknown as Location)
  render(<App />)
  fireEvent.change(await screen.findByLabelText('Title'), { target: { value: 'Learn C++' } })
  await press('Create')
  await waitFor(() => expect(calls.some((c) => c.method === 'POST')).toBe(true))
  vi.mocked(window.location).pathname = '/'
  fireEvent.popState(window)
  await screen.findByRole('heading', { name: 'Dashboard' })
  await slow.send()

  expect(assign).not.toHaveBeenCalled()
})
