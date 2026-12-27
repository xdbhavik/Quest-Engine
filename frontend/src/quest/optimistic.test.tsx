import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from '../App'
import { empty, fakeServer, json, offline } from '../testServer'
import { completed } from './optimistic'
import { enrollmentDetail, questNode } from './testData'

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token'
  window.history.replaceState(null, '', '/enrollments/e1')
  vi.stubGlobal('matchMedia', () => ({ matches: true }))
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
  window.history.replaceState(null, '', '/')
})

const account = { id: 'u1', username: 'ann', dailyBudgetMinutes: 60, xp: { total: 0, level: 1 } }
const item = { key: 'i1', label: 'Read', estimatedMinutes: 5, done: false }
const started = enrollmentDetail({
  nodes: [
    questNode('n1', 'Basics', { state: 'IN_PROGRESS', checklist: [item] }),
    questNode('n2', 'A game', { state: 'LOCKED' }),
  ],
})
const COMPLETE = 'POST /api/enrollments/e1/nodes/n1/complete'
const TICK = 'PUT /api/enrollments/e1/checklist/i1'
const refused = json({ code: 'CONFLICT', message: 'Not now.' }, 409)
const expired = json({ code: 'UNAUTHORIZED', message: 'x' }, 401)

/** An answer held back until `send` is called. */
function held(answer: ReturnType<typeof json>) {
  let release = () => {}
  const wait = new Promise<void>((done) => (release = done))
  return {
    answer: async () => {
      await wait
      return answer()
    },
    send: async () => {
      release()
      await new Promise((done) => setTimeout(done, 20))
    },
  }
}

function open(routes: Parameters<typeof fakeServer>[0]) {
  const calls = fakeServer({
    'GET /api/health': json({ status: 'UP' }),
    'GET /api/me': json(account),
    'GET /api/enrollments/e1': json(started),
    ...routes,
  })
  render(<App />)
  return calls
}

const step = (title: string) =>
  within(screen.getByRole('list', { name: 'Steps' }))
    .getByRole('button', { name: title })
    .closest('li')!.textContent
const box = () => screen.getByRole('checkbox') as HTMLInputElement
const drawer = () => within(screen.getByRole('complementary'))

async function choose() {
  fireEvent.click(await screen.findByRole('button', { name: 'Basics' }))
}

async function complete() {
  vi.spyOn(window, 'confirm').mockReturnValue(true)
  await choose()
  fireEvent.click(drawer().getByRole('button', { name: 'Complete' }))
}

test('only what has everything it needs is unlocked', () => {
  const detail = enrollmentDetail({
    nodes: [
      questNode('a', 'A', { state: 'IN_PROGRESS' }),
      questNode('b', 'B'),
      questNode('c', 'C', { state: 'CREDITED' }),
      questNode('one', 'Needs A and B', { state: 'LOCKED' }),
      questNode('two', 'Needs A and C', { state: 'LOCKED' }),
      questNode('later', 'Needs two', { state: 'LOCKED' }),
    ],
    edges: [
      { from: 'a', to: 'one' },
      { from: 'b', to: 'one' },
      { from: 'a', to: 'two' },
      { from: 'c', to: 'two' },
      { from: 'two', to: 'later' },
    ],
  })

  expect(completed(detail, 'a').nodes.map((node) => node.state)).toEqual([
    'COMPLETED',
    'AVAILABLE',
    'CREDITED',
    'LOCKED',
    'AVAILABLE',
    'LOCKED',
  ])
})

test('a completion shows at once, with what it unlocks', async () => {
  const slow = held(json({}))
  open({ [COMPLETE]: slow.answer })
  await complete()

  await waitFor(() => expect(step('Basics')).toContain('Completed'))
  expect(step('A game')).toContain('Available')
  await slow.send()
})

test.each([
  ['a refusal', refused, 'Not now.'],
  ['no answer', offline, 'The server is unavailable.'],
])('a completion is taken back after %s', async (_name, answer, message) => {
  const slow = held(json({}))
  // Held, so that the prediction is seen before it is undone. The later read fails too: the undoing is the page's own.
  open({
    'GET /api/enrollments/e1': [json(started), offline],
    [COMPLETE]: async () => {
      await slow.answer()
      return answer()
    },
  })
  await complete()
  await waitFor(() => expect(step('Basics')).toContain('Completed'))
  await slow.send()

  await waitFor(() => expect(step('Basics')).toContain('In progress'))
  expect(step('A game')).toContain('Locked')
  expect(drawer().getAllByRole('alert')[0]!.textContent).toContain(message)
})

test('a tick shows at once and is taken back when refused', async () => {
  const slow = held(refused)
  open({ 'GET /api/enrollments/e1': [json(started), offline], [TICK]: slow.answer })
  await choose()
  fireEvent.click(box())

  await waitFor(() => expect(box().checked).toBe(true))
  await slow.send()
  await waitFor(() => expect(box().checked).toBe(false))
})

test('one change at a time, also after the page was left and opened again', async () => {
  const slow = held(json({}))
  const calls = open({ [TICK]: slow.answer, 'GET /api/enrollments?page=0': json({ enrollments: [] }) })
  await choose()
  fireEvent.click(box())
  await waitFor(() => expect(calls.some((c) => c.method === 'PUT')).toBe(true))
  // Left for another page, and back again.
  for (const path of ['/nowhere', '/enrollments/e1']) {
    window.history.pushState(null, '', path)
    fireEvent.popState(window)
  }
  await choose()
  fireEvent.click(box())

  await screen.findByText(/still being saved/)
  expect(calls.filter((c) => c.method === 'PUT')).toHaveLength(1)
  await slow.send()
  // Saved now, so there is nothing left to wait for.
  await waitFor(() => expect(screen.queryByText(/still being saved/)).toBeNull())
  fireEvent.click(box())
  await waitFor(() => expect(calls.filter((c) => c.method === 'PUT')).toHaveLength(2))
})

test('a late 401 after signing out and in again does not end the new session', async () => {
  const slow = held(expired)
  open({
    [TICK]: slow.answer,
    'POST /api/auth/logout': empty(204),
    'POST /api/auth/login': json(account),
  })
  await choose()
  fireEvent.click(box())
  fireEvent.click(screen.getByRole('button', { name: 'Sign out' }))
  fireEvent.change(await screen.findByLabelText('Email'), { target: { value: 'ann@example.com' } })
  fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'secret' } })
  fireEvent.click(screen.getByRole('button', { name: 'Sign in' }))
  await choose()
  await slow.send()

  expect(screen.queryByRole('heading', { name: 'Sign in' })).toBeNull()
  expect(box().checked).toBe(false)
})
