import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from './App'
import { fakeServer, json } from './testServer'

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token'
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

const health = json({ status: 'UP' })
const me = json({ id: 'u1', username: 'ann', xp: { total: 120, level: 2 } })
const refused = json({ code: 'FORBIDDEN', message: 'No.' }, 403)

function queue(changes: object = {}) {
  return json({ budgetMinutes: 60, spentMinutes: 0, remainingMinutes: 60, items: [], emptyReason: null, ...changes })
}

function enrollments(list: object[], page = 0, hasMore = false) {
  return json({ enrollments: list, page, hasMore })
}

const quest = (id: string, title: string, status = 'ACTIVE') => ({ id, title, status, targetDate: null })

function open(routes: Parameters<typeof fakeServer>[0]) {
  fakeServer({ 'GET /api/health': health, 'GET /api/me': me, ...routes })
  return render(<App />)
}

test('shows the level, the queue, the active quests and both ways to start', async () => {
  open({
    'GET /api/me/daily': queue({
      spentMinutes: 10,
      remainingMinutes: 50,
      items: [{ enrollmentId: 'e1', nodeKey: 'n1', title: 'Basics', roadmapTitle: 'C++', minutes: 30, partial: true }],
    }),
    'GET /api/enrollments?page=0': enrollments([quest('e1', 'C++'), quest('e2', 'Given up', 'ABANDONED')]),
  })

  await screen.findByText('Level 2, 120 XP')
  expect((await screen.findByRole('link', { name: 'Basics' })).getAttribute('href')).toBe('/enrollments/e1')
  expect(screen.getByText('10 of 60 minutes used, 50 left.')).toBeTruthy()
  expect(screen.getByText(/30 minutes \(part of it\)/)).toBeTruthy()
  expect((await screen.findByRole('link', { name: 'C++' })).getAttribute('href')).toBe('/enrollments/e1')
  expect(screen.queryByText('Given up')).toBeNull()
  expect(screen.getByRole('link', { name: /from the catalog/ }).getAttribute('href')).toBe('/catalog')
  expect(screen.getByRole('link', { name: /by hand/ }).getAttribute('href')).toBe('/roadmaps')
})

test.each([
  ['NO_ELIGIBLE_WORK', 'There is no work waiting for you.'],
  ['BUDGET_SPENT', "Today's minutes are used up. Come back tomorrow."],
])('explains an empty queue: %s', async (emptyReason, shown) => {
  open({ 'GET /api/me/daily': queue({ emptyReason }), 'GET /api/enrollments?page=0': enrollments([]) })

  await screen.findByText(shown)
  await screen.findByText('You have no active quests yet.')
})

test('looks for an active quest behind a page of finished ones', async () => {
  open({
    'GET /api/me/daily': queue(),
    'GET /api/enrollments?page=0': enrollments([quest('e1', 'Done', 'COMPLETED')], 0, true),
    'GET /api/enrollments?page=1': enrollments([quest('e2', 'Old but active')], 1),
  })
  fireEvent.click(await screen.findByRole('button', { name: 'Look for older quests' }))

  await screen.findByRole('link', { name: 'Old but active' })
  expect(screen.queryByText('You have no active quests yet.')).toBeNull()
})

test('one part failing leaves the rest', async () => {
  open({ 'GET /api/me/daily': refused, 'GET /api/enrollments?page=0': enrollments([quest('e1', 'C++')]) })

  await screen.findByRole('link', { name: 'C++' })
  expect((await screen.findByRole('alert')).textContent).toBe('No.')
})

const entry = {
  goal: 'Learn C++',
  aliases: ['C plus plus'],
  roadmapId: 'aaaa',
  title: '<b>C++</b>',
  summary: 'From nothing to a game.',
  versionNo: 1,
  nodeCount: 12,
  estimatedMinutes: 600,
}

test('lists the catalog with a way to start each, markup left inert', async () => {
  window.history.replaceState(null, '', '/catalog')
  const view = open({ 'GET /api/catalog': json({ entries: [entry] }) })

  await screen.findByRole('heading', { name: '<b>C++</b>' })
  expect(view.container.querySelector('b')).toBeNull()
  expect(screen.getByText(/12 steps, about 600 minutes in all.*also: C plus plus/)).toBeTruthy()
  expect(screen.getByRole('link', { name: 'Start <b>C++</b>' }).getAttribute('href')).toBe('/roadmaps/aaaa/enroll')
})

test.each([
  ['an empty catalog', json({ entries: [] }), /no ready-made roadmaps yet/],
  ['a refusal', refused, /No\./],
])('says so for %s', async (_name, answer, shown) => {
  window.history.replaceState(null, '', '/catalog')
  open({ 'GET /api/catalog': answer })

  await screen.findByText(shown)
})
