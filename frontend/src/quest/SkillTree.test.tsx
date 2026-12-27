import { act, cleanup, fireEvent, render, screen, within } from '@testing-library/react'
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

const step = (title: RegExp) => screen.getByRole('button', { name: title })
const press = (key: string) => fireEvent.keyDown(document.activeElement!, { key })
const focused = () => document.activeElement!.getAttribute('data-key')
const tabStops = () => [...document.querySelectorAll('g[tabindex="0"]')].map((each) => each.getAttribute('data-key'))

test('names each step with its state and what it needs', async () => {
  await open()

  expect(step(/^A game/).getAttribute('aria-label')).toBe(
    'A game, Locked, 30 minutes, required goal, on the critical path, needs A tool',
  )
  expect(step(/^A tool/).getAttribute('aria-label')).toBe(
    'A tool, In progress, 30 minutes, on the critical path, a step it needs was reopened, needs Basics, Practice',
  )
  screen.getByRole('group', { name: /Skill tree of 4 steps/ })
})

test('is one tab stop, and the arrow keys move along links and within a column', async () => {
  await open()
  const [first] = tabStops()
  expect(tabStops()).toHaveLength(1)
  act(() => (document.querySelector(`g[data-key="${first}"]`) as SVGGElement).focus())

  press('ArrowRight')
  expect(focused()).toBe('n3')
  press('ArrowRight')
  expect(focused()).toBe('n4')
  expect(tabStops()).toEqual(['n4'])
  press('ArrowLeft')
  press('ArrowLeft')
  // n1 and n2 share the first column. Which of them is on top is the layout's choice.
  const transform = (key: string) => document.querySelector(`g[data-key="${key}"]`)!.getAttribute('transform')!
  const top = (key: string) => Number(transform(key).split(' ')[1]!.replace(')', ''))
  const [upper, lower] = ['n1', 'n2'].sort((a, b) => top(a) - top(b))
  press('ArrowUp')
  expect(focused()).toBe(upper)
  press('ArrowDown')
  expect(focused()).toBe(lower)
  press('End')
  expect(focused()).toBe('n4')
  press('Home')
  expect(focused()).toBe(first)
})

test('keeps the page still for an arrow that leads nowhere, and leaves other keys alone', async () => {
  await open()
  act(() => (step(/^A game/) as unknown as SVGGElement).focus())

  expect(press('ArrowRight')).toBe(false)
  expect(focused()).toBe('n4')
  expect(press('a')).toBe(true)
  expect(fireEvent.keyDown(document.activeElement!, { key: 'ArrowLeft', altKey: true })).toBe(true)
  expect(focused()).toBe('n4')
})

test.each(['Enter', ' '])('opens a step with "%s" and gives the focus back on Escape', async (key) => {
  await open()
  act(() => (step(/^A tool/) as unknown as SVGGElement).focus())

  press(key)
  const drawer = within(screen.getByRole('complementary'))
  expect(document.activeElement).toBe(drawer.getByRole('heading', { name: 'A tool' }))
  expect(step(/^A tool/).getAttribute('aria-expanded')).toBe('true')
  press('Escape')

  expect(screen.queryByRole('complementary')).toBeNull()
  expect(focused()).toBe('n3')
})
