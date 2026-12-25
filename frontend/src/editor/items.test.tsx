import { cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { fakeServer, json } from '../testServer'
import { RoadmapPage } from './RoadmapPage'
import { ann, nodeView, roadmapDetail } from './testData'

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token'
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

const resource = (title: string, url: string) =>
  ({ kind: 'DOC', url, title, cost: 'FREE', language: 'en', level: null }) as const

function detail(changes: Parameters<typeof nodeView>[2] = {}) {
  const node = nodeView('n1', 'Basics', {
    requiredGoal: true,
    checklist: [
      { key: 'c1', label: 'Read', estimatedMinutes: 10 },
      { key: 'c2', label: 'Try', estimatedMinutes: 20 },
    ],
    resources: [resource('Guide', 'https://example.com/guide'), resource('Video', 'http://example.com/video')],
    ...changes,
  })
  return roadmapDetail({ latestVersion: { id: 'v1', versionNo: 1, nodes: [node], edges: [] } })
}

async function open(found = detail()) {
  const calls = fakeServer({
    'GET /api/roadmaps/aaaa': json(found),
    'PUT /api/roadmaps/aaaa/draft': json({ version: found.latestVersion, assignedKeys: {} }),
  })
  const view = render(<RoadmapPage id="aaaa" me={ann} onSignedOut={vi.fn()} />)
  await screen.findByRole('heading', { name: 'Learn C++' })
  return { calls, view }
}

async function editNode() {
  const opened = await open()
  press('Edit mode: off')
  press('Basics')
  return opened
}

const press = (name: string) => fireEvent.click(screen.getByRole('button', { name }))
const entry = (name: string) => within(screen.getByRole('group', { name }))

async function savedNode(calls: Awaited<ReturnType<typeof open>>['calls']) {
  press('Save')
  await screen.findByText(/Saved as version/)
  return (calls.find((c) => c.method === 'PUT')!.body as { nodes: Record<string, unknown>[] }).nodes[0]!
}

test('adds, changes and removes checklist items', async () => {
  const { calls } = await editNode()
  press('Remove checklist item 1')
  expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Add checklist item' }))
  press('Add checklist item')
  const added = entry('Checklist item 2')
  expect(document.activeElement).toBe(added.getByLabelText('Label'))
  fireEvent.change(added.getByLabelText('Label'), { target: { value: 'Build' } })
  fireEvent.change(added.getByLabelText('Minutes'), { target: { value: '15' } })

  expect((await savedNode(calls)).checklist).toEqual([
    { key: 'c2', label: 'Try', estimatedMinutes: 20 },
    { key: null, label: 'Build', estimatedMinutes: 15 },
  ])
})

test('reorders checklist items, keeping their keys and the focus', async () => {
  const { calls } = await editNode()
  press('Move checklist item 2 up')
  // It is first now and cannot go further up, so focus stays with it on the other button.
  expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Move checklist item 1 down' }))

  expect((await savedNode(calls)).checklist).toEqual([
    { key: 'c2', label: 'Try', estimatedMinutes: 20 },
    { key: 'c1', label: 'Read', estimatedMinutes: 10 },
  ])
})

test('adds a resource with every field and reorders resources', async () => {
  const { calls } = await editNode()
  press('Add resource')
  const added = entry('Resource 3')
  const set = (label: string, value: string) =>
    fireEvent.change(added.getByLabelText(label), { target: { value } })
  set('Kind', 'PRACTICE')
  set('Resource title', 'Exercises')
  set('Address', 'https://example.com/x')
  set('Cost', 'PAID')
  set('Language', 'de')
  set('Level', 'ADVANCED')
  press('Move resource 3 up')
  press('Remove resource 1')

  expect((await savedNode(calls)).resources).toEqual([
    {
      kind: 'PRACTICE',
      url: 'https://example.com/x',
      title: 'Exercises',
      cost: 'PAID',
      language: 'de',
      level: 'ADVANCED',
    },
    resource('Video', 'http://example.com/video'),
  ])
})

test('stops at twenty checklist items', async () => {
  const checklist = Array.from({ length: 20 }, (_, i) => ({ key: `c${i}`, label: `${i}`, estimatedMinutes: 1 }))
  await open(detail({ checklist }))
  press('Edit mode: off')
  press('Basics')

  expect(screen.getByRole<HTMLButtonElement>('button', { name: 'Add checklist item' }).disabled).toBe(true)
})

test('shows web addresses as links that give nothing away', async () => {
  await open()
  const link = screen.getByRole('link', { name: 'Guide' })

  expect(link.getAttribute('href')).toBe('https://example.com/guide')
  expect(link.getAttribute('rel')).toBe('noopener noreferrer')
  expect(within(screen.getByRole('list', { name: 'Checklist' })).getAllByRole('listitem')).toHaveLength(2)
})

test.each(['javascript:alert(1)', 'JaVaScRiPt:alert(1)', ' javascript:alert(1)', 'data:text/html,x', '//evil.example'])(
  'never makes a link of %s, typed or stored',
  async (url) => {
    const { view } = await open(detail({ resources: [resource('Bad', url)] }))
    expect(view.container.querySelector('a')).toBeNull()

    press('Edit mode: off')
    press('Basics')
    expect(screen.getByText('Only http and https addresses can be saved.')).toBeTruthy()
    press('Edit mode: on')
    expect(view.container.querySelector('a')).toBeNull()
  },
)
