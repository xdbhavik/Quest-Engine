import { cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from './App'
import { fakeServer, json } from './testServer'

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token'
  window.history.replaceState(null, '', '/daily')
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

const account = json({ id: 'u1', username: 'ann', dailyBudgetMinutes: 60, xp: { total: 0, level: 1 } })
const queue = (changes: object = {}) =>
  json({ budgetMinutes: 60, spentMinutes: 0, remainingMinutes: 60, items: [], emptyReason: null, ...changes })
const quests = (...titles: string[]) =>
  json({
    enrollments: titles.map((title, i) => ({ id: `e${i + 1}`, title, status: 'ACTIVE', targetDate: null })),
    page: 0,
    hasMore: false,
  })
const item = (changes: object = {}) => ({
  enrollmentId: 'e1',
  roadmapTitle: 'C++',
  nodeKey: 'n1',
  title: 'Basics',
  state: 'AVAILABLE',
  prerequisiteReopened: false,
  remainingMinutes: 30,
  minutes: 30,
  partial: false,
  ...changes,
})

function open(routes: Parameters<typeof fakeServer>[0]) {
  const calls = fakeServer({
    'GET /api/health': json({ status: 'UP' }),
    'GET /api/me': account,
    'GET /api/enrollments?page=0': quests('C++'),
    ...routes,
  })
  render(<App />)
  return calls
}

const bar = () => screen.getByRole('progressbar', { name: 'Minutes used today' }) as HTMLProgressElement

test('shows the budget and the sessions, with what a partial one means', async () => {
  open({
    'GET /api/me/daily': queue({
      spentMinutes: 10,
      remainingMinutes: 50,
      items: [
        item({ state: 'IN_PROGRESS', prerequisiteReopened: true }),
        item({ nodeKey: 'n2', title: 'A game', minutes: 20, remainingMinutes: 90, partial: true }),
      ],
    }),
  })

  await screen.findByText('10 of 60 minutes used, 50 left.')
  expect([bar().value, bar().max]).toEqual([10, 60])
  const [whole, part] = within(screen.getByRole('list', { name: "Today's sessions" })).getAllByRole('listitem')
  expect(whole!.textContent).toBe('Basics from C++, 30 minutes, in progress, a step it needs was reopened')
  expect(part!.textContent).toContain('Part of it: 20 of the 90 minutes left in this step.')
  expect(part!.textContent).toContain('With nothing ticked, no budget is used and this will be offered again.')
  expect(screen.getByRole('link', { name: 'A game' }).getAttribute('href')).toBe('/enrollments/e1')
  expect(screen.queryByRole('combobox')).toBeNull()
  expect(screen.getByRole('link', { name: 'Daily quest' }).getAttribute('aria-current')).toBe('page')
})

test.each([
  ['NO_ELIGIBLE_WORK', 'There is no work waiting for you.'],
  ['BUDGET_SPENT', "Today's minutes are used up. Come back tomorrow."],
])('explains an empty queue: %s', async (emptyReason, shown) => {
  open({ 'GET /api/me/daily': queue({ emptyReason }) })

  await screen.findByText(shown)
  expect(screen.queryByRole('list', { name: "Today's sessions" })).toBeNull()
})

test('one quest can be looked at alone, and says when other work has the minutes', async () => {
  const calls = open({
    'GET /api/enrollments?page=0': quests('C++', 'Drawing'),
    'GET /api/me/daily': queue({ items: [item()] }),
    'GET /api/enrollments/e2/daily': queue({ emptyReason: 'NOT_IN_TODAYS_QUEUE' }),
  })

  fireEvent.change(await screen.findByRole('combobox', { name: 'Show' }), { target: { value: 'e2' } })

  await screen.findByText(/Other work takes today's remaining minutes/)
  expect(calls.find((c) => c.path === '/api/enrollments/e2/daily')!.headers['X-Account-Id']).toBe('u1')
})

test('the bar stops at full when more than the budget was spent', async () => {
  open({ 'GET /api/me/daily': queue({ spentMinutes: 90, remainingMinutes: 0, emptyReason: 'BUDGET_SPENT' }) })

  await screen.findByText('90 of 60 minutes used, 0 left.')
  expect(bar().value).toBe(60)
})

test('says why the queue could not be read', async () => {
  open({ 'GET /api/me/daily': json({ code: 'FORBIDDEN', message: 'No.' }, 403) })

  expect((await screen.findByRole('alert')).textContent).toBe('No.')
  expect(screen.queryByRole('progressbar')).toBeNull()
})

test('an ended session asks for a sign-in', async () => {
  open({ 'GET /api/me/daily': json({ code: 'UNAUTHORIZED', message: 'x' }, 401) })

  await screen.findByRole('heading', { name: 'Sign in' })
})
