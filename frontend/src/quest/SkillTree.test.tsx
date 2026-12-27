import { cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from '../App'
import { fakeServer, json } from '../testServer'
import { enrollmentDetail, questNode } from './testData'

beforeEach(() => {
  window.history.replaceState(null, '', '/enrollments/e1')
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

const detail = enrollmentDetail({
  nodes: [
    questNode('n1', 'Basics', { state: 'COMPLETED' }),
    questNode('n2', 'Practice', { state: 'CREDITED' }),
    questNode('n3', 'A tool', { state: 'IN_PROGRESS', prerequisiteReopened: true }),
    questNode('n4', 'A game', { state: 'LOCKED', requiredGoal: true }),
  ],
  edges: [
    { from: 'n1', to: 'n3' },
    { from: 'n2', to: 'n3' },
    { from: 'n3', to: 'n4' },
  ],
  criticalPath: ['n3', 'n4'],
})

async function open() {
  fakeServer({
    'GET /api/health': json({ status: 'UP' }),
    'GET /api/me': json({ id: 'u1', username: 'ann', dailyBudgetMinutes: 60, xp: { total: 0, level: 1 } }),
    'GET /api/enrollments/e1': json(detail),
  })
  const view = render(<App />)
  await screen.findByRole('group', { name: 'Show the steps as' })
  const find = (selector: string) => view.container.querySelector(selector)!
  return { view, find }
}

const pressed = (name: string) => screen.getByRole('button', { name }).getAttribute('aria-pressed')

test('tells each state by icon, word and border class, and marks the rest in words', async () => {
  const { find } = await open()

  const text = (key: string) => find(`g[data-key="${key}"]`).textContent
  expect(text('n1')).toContain('✓ Completed')
  expect(text('n2')).toContain('★ Already known')
  expect(text('n3')).toContain('◐ In progress')
  expect(text('n3')).toContain('Needed step reopened')
  expect(text('n4')).toContain('⊘ Locked')
  expect(text('n4')).toContain('Required goal · Critical path')
  expect(text('n1')).not.toContain('Critical path')
  expect(find('g[data-key="n1"] .inner')).not.toBeNull()
  expect(find('g[data-key="n4"]').getAttribute('class')).toContain('locked')
})

test('thickens the critical path and dims the links into locked steps', async () => {
  const { find } = await open()

  const link = (name: string) => find(`[data-link="${name}"]`).getAttribute('class')
  expect(link('n3 n4')).toBe('edge critical dim')
  expect(link('n1 n3')).toBe('edge')
})

test('opens a step in the drawer by clicking it', async () => {
  const { find } = await open()

  fireEvent.click(find('g[data-key="n3"]'))

  within(screen.getByRole('complementary')).getByRole('heading', { name: 'A tool' })
})

test('starts with the graph on a wide screen, and with the list on a narrow one', async () => {
  await open()
  expect(pressed('Graph')).toBe('true')
  expect(screen.queryByRole('list', { name: 'Steps' })).toBeNull()
  cleanup()

  const asked = vi.fn(() => ({ matches: true }))
  vi.stubGlobal('matchMedia', asked)
  window.history.replaceState(null, '', '/enrollments/e1')
  await open()

  expect(asked).toHaveBeenCalledWith('(max-width: 48rem)')
  expect(pressed('List')).toBe('true')
  screen.getByRole('list', { name: 'Steps' })
})

test('lets the learner switch between the two', async () => {
  const { find } = await open()

  fireEvent.click(screen.getByRole('button', { name: 'List' }))
  screen.getByRole('list', { name: 'Steps' })
  fireEvent.click(screen.getByRole('button', { name: 'Graph' }))

  expect(find('g[data-key="n1"]')).not.toBeNull()
})

test('lists the steps when the graph cannot be drawn', async () => {
  vi.stubGlobal('Worker', undefined)
  await open()

  expect((await screen.findByRole('alert')).textContent).toContain('could not be drawn')
  screen.getByRole('list', { name: 'Steps' })
  expect(pressed('List')).toBe('true')
})
