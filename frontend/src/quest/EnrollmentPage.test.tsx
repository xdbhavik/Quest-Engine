import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from '../App'
import { fakeServer, json } from '../testServer'
import { inOrder } from './progress'
import { enrollmentDetail, questNode } from './testData'

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token'
  window.history.replaceState(null, '', '/enrollments/e1')
  // These are about list mode, which is what a narrow screen starts in.
  vi.stubGlobal('matchMedia', () => ({ matches: true }))
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
  window.history.replaceState(null, '', '/')
})

const account = { id: 'u1', username: 'ann', dailyBudgetMinutes: 60, xp: { total: 0, level: 1 } }
const basics = (changes: Parameters<typeof questNode>[2] = {}) =>
  enrollmentDetail({ nodes: [questNode('n1', 'Basics', changes)], edges: [], criticalPath: [] })

function open(routes: Parameters<typeof fakeServer>[0]) {
  const calls = fakeServer({
    'GET /api/health': json({ status: 'UP' }),
    'GET /api/me': json(account),
    ...routes,
  })
  render(<App />)
  return calls
}

async function choose(title: string) {
  fireEvent.click(await screen.findByRole('button', { name: title }))
  return within(screen.getByRole('complementary'))
}

const sent = (calls: ReturnType<typeof open>) => calls.filter((c) => c.method !== 'GET')

test('orders every step after those it needs', () => {
  const nodes = [questNode('c', 'C'), questNode('b', 'B'), questNode('a', 'A')]
  const edges = [
    { from: 'a', to: 'b' },
    { from: 'b', to: 'c' },
  ]

  expect(inOrder(nodes, edges).map((node) => node.key)).toEqual(['a', 'b', 'c'])
})

test('lists every step with its state in words and what it needs', async () => {
  open({
    'GET /api/enrollments/e1': json(
      enrollmentDetail({
        nodes: [
          questNode('n2', 'A game', { requiredGoal: true, state: 'LOCKED' }),
          questNode('n1', 'Basics', { state: 'CREDITED' }),
        ],
        criticalPath: ['n2'],
      }),
    ),
  })

  const steps = within(await screen.findByRole('list', { name: 'Steps' })).getAllByRole('listitem')
  expect(steps.map((step) => step.textContent)).toEqual([
    'Basics Already known, 30 minutes',
    'A game Locked, 30 minutes, required goal, on the critical pathNeeds: Basics',
  ])
})

test('opens a step in the drawer and closes it with Escape, giving the focus back', async () => {
  open({
    'GET /api/enrollments/e1': json(
      basics({
        description: '<b>bold</b>',
        resourceFit: 'FITS',
        resources: [
          { kind: 'DOC', url: 'https://example.com', title: 'Guide', cost: 'FREE', language: 'en', level: null },
          { kind: 'DOC', url: 'javascript:alert(1)', title: 'Bad', cost: 'FREE', language: 'en', level: null },
        ],
      }),
    ),
  })
  const drawer = await choose('Basics')

  expect(document.activeElement).toBe(drawer.getByRole('heading', { name: 'Basics' }))
  drawer.getByText('<b>bold</b>')
  expect(drawer.getByRole('link', { name: 'Guide' }).getAttribute('rel')).toBe('noopener noreferrer')
  expect(drawer.queryByRole('link', { name: 'Bad' })).toBeNull()
  fireEvent.keyDown(document.activeElement!, { key: 'Escape' })
  expect(screen.queryByRole('complementary')).toBeNull()
  expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Basics' }))
})

test('starts a step and then offers what can be done next', async () => {
  const calls = open({
    'GET /api/enrollments/e1': [json(basics()), json(basics({ state: 'IN_PROGRESS' }))],
    'POST /api/enrollments/e1/nodes/n1/start': json({}),
  })
  const drawer = await choose('Basics')
  fireEvent.click(drawer.getByRole('button', { name: 'Start' }))
  fireEvent.click(drawer.getByRole('button', { name: 'Start' }))

  await drawer.findByRole('button', { name: 'Complete' })
  drawer.getByRole('button', { name: 'Stop working on it' })
  expect(sent(calls)).toHaveLength(1)
})

test('asks before completing with open checklist items', async () => {
  const item = { key: 'i1', label: 'Read it', estimatedMinutes: 5, done: false }
  const calls = open({
    'GET /api/enrollments/e1': json(basics({ state: 'IN_PROGRESS', checklist: [item] })),
    'POST /api/enrollments/e1/nodes/n1/complete': json({}),
  })
  const ask = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValue(true)
  const drawer = await choose('Basics')
  fireEvent.click(drawer.getByRole('button', { name: 'Complete' }))
  expect(ask).toHaveBeenCalledWith('1 checklist item is not ticked. Complete anyway?')
  expect(sent(calls)).toEqual([])
  fireEvent.click(drawer.getByRole('button', { name: 'Complete' }))

  await waitFor(() => expect(sent(calls)).toHaveLength(1))
})

test('ticks a checklist item', async () => {
  const item = { key: 'i1', label: 'Read it', estimatedMinutes: 5, done: false }
  const calls = open({
    'GET /api/enrollments/e1': [json(basics({ checklist: [item] })), json(basics({ checklist: [{ ...item, done: true }] }))],
    'PUT /api/enrollments/e1/checklist/i1': json({}),
  })
  const drawer = await choose('Basics')
  const box = drawer.getByRole<HTMLInputElement>('checkbox')
  fireEvent.click(box)

  await waitFor(() => expect(box.checked).toBe(true))
  expect(sent(calls)[0]!.body).toEqual({ done: true })
})

test('shows a refusal and what the step is now', async () => {
  open({
    'GET /api/enrollments/e1': [json(basics()), json(basics({ state: 'LOCKED' }))],
    'POST /api/enrollments/e1/nodes/n1/start': json({ code: 'CONFLICT', message: 'Not in this state.' }, 409),
  })
  const drawer = await choose('Basics')
  fireEvent.click(drawer.getByRole('button', { name: 'Start' }))

  expect((await drawer.findByRole('alert')).textContent).toBe('Not in this state.')
  await waitFor(() => expect(drawer.queryByRole('button', { name: 'Start' })).toBeNull())
})

test('offers nothing to do on an abandoned quest', async () => {
  const item = { key: 'i1', label: 'Read it', estimatedMinutes: 5, done: false }
  open({ 'GET /api/enrollments/e1': json({ ...basics({ checklist: [item] }), status: 'ABANDONED' }) })
  const drawer = await choose('Basics')

  expect(drawer.queryByRole('button', { name: 'Start' })).toBeNull()
  expect(drawer.getByRole<HTMLInputElement>('checkbox').disabled).toBe(true)
  screen.getByText(/You abandoned this quest/)
})

test('says when the quest does not exist', async () => {
  open({ 'GET /api/enrollments/e1': json({ code: 'NOT_FOUND', message: 'No such thing.' }, 404) })

  expect((await screen.findByRole('alert')).textContent).toBe('No such thing.')
})

test('asks before reopening a completed step', async () => {
  const calls = open({
    'GET /api/enrollments/e1': json(basics({ state: 'COMPLETED' })),
    'POST /api/enrollments/e1/nodes/n1/reopen': json({}),
  })
  const ask = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValue(true)
  const drawer = await choose('Basics')
  fireEvent.click(drawer.getByRole('button', { name: 'Reopen' }))
  expect(ask).toHaveBeenCalledWith('Reopen "Basics"? Steps that need it may be locked again. XP already earned is kept.')
  expect(sent(calls)).toEqual([])
  fireEvent.click(drawer.getByRole('button', { name: 'Reopen' }))

  await waitFor(() => expect(sent(calls)).toHaveLength(1))
})
