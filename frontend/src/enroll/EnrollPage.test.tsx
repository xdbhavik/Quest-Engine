import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from '../App'
import { roadmapDetail } from '../editor/testData'
import { enrollmentDetail } from '../quest/testData'
import { empty, fakeServer, json } from '../testServer'

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token'
  window.history.replaceState(null, '', '/roadmaps/aaaa/enroll')
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

const account = { id: 'u1', username: 'ann', dailyBudgetMinutes: 60, xp: { total: 0, level: 1 } }

const detail = roadmapDetail({
  placement: [{ nodeKey: 'n1', from: 'INTERMEDIATE', question: 'Do you know the basics?' }],
})

const refused = (message: string, details: object = {}, status = 409) =>
  json({ code: 'CONFLICT', message, details }, status)

function open(routes: Parameters<typeof fakeServer>[0] = {}) {
  const calls = fakeServer({
    'GET /api/health': json({ status: 'UP' }),
    'GET /api/me': json(account),
    'GET /api/roadmaps/aaaa': json(detail),
    ...routes,
  })
  render(<App />)
  return calls
}

const start = () => fireEvent.click(screen.getByRole('button', { name: 'Start this quest' }))
const posted = (calls: ReturnType<typeof open>) => calls.filter((c) => c.method === 'POST')

test('asks placement questions only from their level, and sends every choice', async () => {
  const calls = open({
    'PATCH /api/me': json({ ...account, dailyBudgetMinutes: 90 }),
    'POST /api/roadmaps/aaaa/enroll': refused('Stop here.'),
  })
  await screen.findByRole('heading', { name: 'Start: Learn C++' })
  expect(screen.queryByLabelText('Do you know the basics?')).toBeNull()
  fireEvent.change(screen.getByLabelText('Your starting level'), { target: { value: 'ADVANCED' } })
  fireEvent.click(screen.getByLabelText('Do you know the basics?'))
  fireEvent.change(screen.getByLabelText('Minutes a day for this quest'), { target: { value: '45' } })
  fireEvent.change(screen.getByLabelText(/across all your quests/), { target: { value: '90' } })
  fireEvent.change(screen.getByLabelText('Target date (optional)'), { target: { value: '2027-03-01' } })
  fireEvent.click(screen.getByLabelText(/Only free/))
  fireEvent.change(screen.getByLabelText(/Resource language/), { target: { value: 'en' } })
  start()

  await screen.findByText('Stop here.')
  expect(calls.find((c) => c.method === 'PATCH')!.body).toEqual({ dailyBudgetMinutes: 90 })
  expect(posted(calls)[0]!.body).toEqual({
    versionId: 'v1',
    startingLevel: 'ADVANCED',
    confirmedNodeKeys: ['n1'],
    dailyMinutes: 45,
    targetDate: '2027-03-01',
    freeOnly: true,
    language: 'en',
  })
})

test('drops a confirmation the lowered level no longer asks, and leaves the account alone', async () => {
  const calls = open({ 'POST /api/roadmaps/aaaa/enroll': refused('Stop here.') })
  const level = await screen.findByLabelText('Your starting level')
  fireEvent.change(level, { target: { value: 'ADVANCED' } })
  fireEvent.click(screen.getByLabelText('Do you know the basics?'))
  fireEvent.change(level, { target: { value: 'BEGINNER' } })
  start()

  await screen.findByText('Stop here.')
  expect(posted(calls)[0]!.body).toMatchObject({ confirmedNodeKeys: [], targetDate: null, language: null })
  expect(calls.some((c) => c.method === 'PATCH')).toBe(false)
})

test('goes to the new quest', async () => {
  open({
    'POST /api/roadmaps/aaaa/enroll': json({ id: 'e1' }, 201),
    'GET /api/enrollments/e1': json(enrollmentDetail()),
  })
  await screen.findByRole('button', { name: 'Start this quest' })
  start()

  await screen.findByRole('group', { name: 'Show the steps as' })
  expect(window.location.pathname).toBe('/enrollments/e1')
})

test('links to the quest already running', async () => {
  open({ 'POST /api/roadmaps/aaaa/enroll': refused('You are already enrolled.', { enrollmentId: 'e9' }) })
  await screen.findByRole('button', { name: 'Start this quest' })
  start()

  const link = await screen.findByRole('link', { name: 'Go to your quest in this roadmap' })
  expect(link.getAttribute('href')).toBe('/enrollments/e9')
})

test('shows the newer version after the roadmap changed', async () => {
  const newer = { ...detail, title: 'Learn C++ again' }
  open({
    'GET /api/roadmaps/aaaa': [json(detail), json(newer)],
    'POST /api/roadmaps/aaaa/enroll': refused('The roadmap has changed.', { latestVersionId: 'v2' }),
  })
  await screen.findByRole('button', { name: 'Start this quest' })
  start()

  expect((await screen.findByRole('alert')).textContent).toMatch(/has changed.*start again/)
  screen.getByRole('heading', { name: 'Start: Learn C++ again' })
})

test('names the field the server refused', async () => {
  open({
    'POST /api/roadmaps/aaaa/enroll': json(
      {
        code: 'VALIDATION_FAILED',
        message: 'Some fields are not valid.',
        details: { fields: [{ field: 'targetDate', message: 'must be from today' }] },
      },
      400,
    ),
  })
  await screen.findByRole('button', { name: 'Start this quest' })
  start()

  await screen.findByText('Some fields are not valid. targetDate must be from today')
})

test('enrolls nobody when another account has signed in', async () => {
  const calls = open({ 'GET /api/me': [json(account), json({ ...account, id: 'u2', username: 'bob' })] })
  await screen.findByRole('button', { name: 'Start this quest' })
  start()

  await screen.findByText('You are now signed in as bob, so nothing was created.')
  expect(posted(calls)).toEqual([])
})

test('cannot start a roadmap with no saved version', async () => {
  open({ 'GET /api/roadmaps/aaaa': json(roadmapDetail({ latestVersion: null, latestVersionNo: null })) })

  await screen.findByText(/no saved version yet/)
  expect(screen.queryByRole('button', { name: 'Start this quest' })).toBeNull()
})

test('never sends an untouched account budget back over a newer one', async () => {
  const newer = { ...account, dailyBudgetMinutes: 90 }
  const calls = open({
    'GET /api/me': [json(account), json(newer)],
    'POST /api/roadmaps/aaaa/enroll': refused('Stop here.'),
  })
  await screen.findByRole('button', { name: 'Start this quest' })
  // Changed elsewhere, and read again when the window is picked up.
  fireEvent(window, new Event('focus'))
  const field = screen.getByLabelText<HTMLInputElement>(/across all your quests/)
  await waitFor(() => expect(field.value).toBe('90'))
  start()

  await screen.findByText('Stop here.')
  expect(calls.some((c) => c.method === 'PATCH')).toBe(false)
})

/** Sends a changed account budget, and holds the answer until the returned function is called. */
async function savingBudget(routes: Parameters<typeof fakeServer>[0] = {}) {
  let release = () => {}
  const wait = new Promise<void>((done) => (release = done))
  const calls = open({
    'PATCH /api/me': async () => {
      await wait
      return json({ ...account, dailyBudgetMinutes: 90 })()
    },
    'POST /api/roadmaps/aaaa/enroll': refused('Stop here.'),
    ...routes,
  })
  fireEvent.change(await screen.findByLabelText(/across all your quests/), { target: { value: '90' } })
  start()
  await waitFor(() => expect(calls.some((c) => c.method === 'PATCH')).toBe(true))
  return async () => {
    release()
    await new Promise((done) => setTimeout(done, 20))
  }
}

function goTo(path: string) {
  window.history.pushState(null, '', path)
  fireEvent.popState(window)
}

test('keeps a saved budget when the page was left before the answer', async () => {
  const answer = await savingBudget()
  goTo('/nowhere')
  await answer()
  goTo('/roadmaps/aaaa/enroll')

  const field = await screen.findByLabelText<HTMLInputElement>(/across all your quests/)
  expect(field.value).toBe('90')
})

test('a budget saved after signing out does not sign in again', async () => {
  const answer = await savingBudget({ 'POST /api/auth/logout': empty(204) })
  fireEvent.click(screen.getByRole('button', { name: 'Sign out' }))
  await screen.findByRole('heading', { name: 'Sign in' })
  await answer()

  screen.getByRole('heading', { name: 'Sign in' })
})
