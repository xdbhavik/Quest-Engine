import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import type { VersionView } from '../api'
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

const PUT = 'PUT /api/roadmaps/aaaa/draft'

function saved(version: Partial<VersionView>, assignedKeys: Record<string, string> = {}) {
  return json({ version: { ...roadmapDetail().latestVersion, id: 'v2', versionNo: 2, ...version }, assignedKeys })
}

async function edit(routes: Parameters<typeof fakeServer>[0] = {}, detail = roadmapDetail()) {
  const calls = fakeServer({ 'GET /api/roadmaps/aaaa': json(detail), ...routes })
  render(<RoadmapPage id="aaaa" me={ann} onSignedOut={vi.fn()} />)
  fireEvent.click(await screen.findByRole('button', { name: 'Edit mode: off' }))
  return calls
}

const press = (name: string) => fireEvent.click(screen.getByRole('button', { name }))
const type = (label: string | RegExp, value: string) =>
  fireEvent.change(screen.getByLabelText(label), { target: { value } })

function body(calls: Awaited<ReturnType<typeof edit>>, index = 0) {
  return calls.filter((c) => c.method === 'PUT')[index]!.body as {
    baseVersionId: string | null
    nodes: Record<string, unknown>[]
    edges: { from: string; to: string }[]
  }
}

test('adds a node, fills it in, links it and marks it a goal, all by form', async () => {
  const calls = await edit({
    [PUT]: saved({ nodes: [nodeView('n3', 'A tool', { requiredGoal: true })], edges: [] }, { 'new:1': 'n3' }),
  })
  press('Add node')
  expect(document.activeElement).toBe(screen.getByLabelText('Node title'))
  type('Node title', 'A tool')
  type('Description', 'Something useful')
  type('Tier (1 to 20)', '3')
  type('Estimated minutes', '45')
  fireEvent.click(screen.getByLabelText('Required goal'))
  type('Add a prerequisite', 'n2')
  press('Add prerequisite')
  press('Save')

  await screen.findByText('Saved as version 2.')
  const sent = body(calls)
  expect(sent.baseVersionId).toBe('v1')
  expect(sent.nodes[2]).toMatchObject({
    key: 'new:1',
    title: 'A tool',
    description: 'Something useful',
    tier: 3,
    estimatedMinutes: 45,
    requiredGoal: true,
  })
  expect(sent.edges).toContainEqual({ from: 'n2', to: 'new:1' })
  expect(calls.at(-1)!.headers['X-XSRF-TOKEN']).toBe('token')
  // The node stays chosen under the key the server gave it.
  expect(screen.getByRole('button', { name: 'A tool' }).getAttribute('aria-pressed')).toBe('true')
})

test('changes a node, removes a prerequisite and deletes a node', async () => {
  const calls = await edit({ [PUT]: saved({}) })
  press('A game')
  type('Node title', 'A better game')
  fireEvent.click(screen.getByLabelText('Required goal'))
  press('Remove prerequisite Basics')
  press('Basics')
  press('Delete node')
  expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Add node' }))
  press('Save')

  await screen.findByText('Saved as version 2.')
  expect(body(calls).nodes).toHaveLength(1)
  expect(body(calls).nodes[0]).toMatchObject({ key: 'n2', title: 'A better game', requiredGoal: false })
  expect(body(calls).edges).toEqual([])
})

test('the next save builds on the version just saved', async () => {
  const calls = await edit({ [PUT]: [saved({}), saved({ id: 'v3', versionNo: 3 })] })
  press('Save')
  await screen.findByText('Saved as version 2.')
  press('Save')

  await screen.findByText('Saved as version 3.')
  expect(body(calls, 1).baseVersionId).toBe('v2')
})

test('the first save of an empty roadmap has no base', async () => {
  const calls = await edit({ [PUT]: saved({}) }, roadmapDetail({ latestVersionId: null, latestVersion: null }))
  press('Add node')
  press('Save')

  await screen.findByText('Saved as version 2.')
  expect(body(calls).baseVersionId).toBeNull()
})

test('a problem seen by the browser does not stop a save', async () => {
  const calls = await edit({ [PUT]: saved({}) })
  press('A game')
  fireEvent.click(screen.getByLabelText('Required goal'))
  expect(screen.getByRole('heading', { name: 'Problems: 1' })).toBeTruthy()
  press('Save')

  await waitFor(() => expect(calls.some((c) => c.method === 'PUT')).toBe(true))
})

test('a refused save keeps what was typed', async () => {
  await edit({ [PUT]: json({ code: 'INVALID_GRAPH', message: 'The roadmap is not valid.' }, 422) })
  press('A game')
  type('Node title', 'Typed')
  press('Save')

  expect((await screen.findByRole('alert')).textContent).toBe('Not saved. The roadmap is not valid.')
  expect(screen.getByLabelText<HTMLInputElement>('Node title').value).toBe('Typed')
})

test('editing is locked while a save is on its way', async () => {
  let answer: (response: Response) => void = () => {}
  await edit({ [PUT]: () => new Promise<Response>((resolve) => (answer = resolve)) })
  press('A game')
  press('Save')

  const add = screen.getByRole('button', { name: 'Add node' })
  expect(add.matches(':disabled')).toBe(true)
  expect(screen.getByLabelText('Node title').matches(':disabled')).toBe(true)

  answer(await saved({})())
  await screen.findByText('Saved as version 2.')
  expect(add.matches(':disabled')).toBe(false)
})
