import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { empty, fakeServer, json, offline } from '../testServer'
import { RoadmapPage } from './RoadmapPage'
import { ann, nodeView, roadmapDetail } from './testData'

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token'
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

const GET = 'GET /api/roadmaps/aaaa'
const PUT = 'PUT /api/roadmaps/aaaa/draft'
const LOGIN = 'POST /api/auth/login'

function saved(versionNo: number) {
  return json({ version: { ...roadmapDetail().latestVersion, id: `v${versionNo}`, versionNo }, assignedKeys: {} })
}

const conflict = json(
  { code: 'CONFLICT', message: 'x', details: { latestVersionId: 'v5', latestVersionNo: 5 } },
  409,
)

/** What someone else saved: they removed the first node and the checklist, and added their own. */
const theirs = json(
  roadmapDetail({
    latestVersionId: 'v5',
    latestVersionNo: 5,
    latestVersion: { id: 'v5', versionNo: 5, nodes: [nodeView('n2', 'Their game', { requiredGoal: true })], edges: [] },
  }),
)

const mineAtFirst = roadmapDetail({
  latestVersion: {
    id: 'v1',
    versionNo: 1,
    nodes: [
      nodeView('n1', 'Basics'),
      nodeView('n2', 'A game', {
        requiredGoal: true,
        checklist: [{ key: 'c1', label: 'Draw a sprite', estimatedMinutes: 5 }],
      }),
    ],
    edges: [{ from: 'n1', to: 'n2' }],
  },
})

async function edit(routes: Parameters<typeof fakeServer>[0]) {
  const calls = fakeServer({ [GET]: json(mineAtFirst), ...routes })
  const onSignedOut = vi.fn()
  const view = render(<RoadmapPage id="aaaa" me={ann} onSignedOut={onSignedOut} />)
  fireEvent.click(await screen.findByRole('button', { name: 'Edit mode: off' }))
  return { calls, onSignedOut, view }
}

const press = (name: string) => fireEvent.click(screen.getByRole('button', { name }))
const type = (label: string | RegExp, value: string) =>
  fireEvent.change(screen.getByLabelText(label), { target: { value } })
const titleField = () => screen.getByLabelText<HTMLInputElement>('Node title')
const sentBy = (calls: ReturnType<typeof fakeServer>, method: string) =>
  calls.filter((call) => call.method === method).map((call) => call.body as Record<string, unknown>)

function retitle(value: string) {
  press('A game')
  type('Node title', value)
}

test('graph failures are shown on the nodes they name, in words', async () => {
  const failures = [{ code: 'CYCLE', nodeKeys: ['n1'], message: 'These nodes are in a cycle.' }]
  const { view } = await edit({
    [PUT]: json({ code: 'INVALID_GRAPH', message: 'The roadmap is not valid.', details: { failures } }, 422),
  })
  press('Save')

  const list = await screen.findByRole('region', { name: 'Refused by the server: 1' })
  expect(within(list).getByRole('listitem').textContent).toBe('⚠ These nodes are in a cycle. Nodes: Basics.')
  const [basics, game] = within(screen.getByRole('list', { name: 'Nodes' })).getAllByRole('listitem')
  expect(basics!.textContent).toContain('Problem: These nodes are in a cycle.')
  expect(game!.textContent).not.toContain('Problem')
  expect(view.container.querySelector('g[data-key="n1"]')!.textContent).toContain('⚠ Problem')
  expect(view.container.querySelector('g[data-key="n2"] .flagged')).toBeNull()
})

test('field failures are put on the node at that place in what was sent', async () => {
  const fields = [
    { field: 'nodes[1].title', message: 'must not be blank' },
    { field: 'nodes[0].resources[0].url', message: 'must be a web address' },
    { field: 'nodes[1].checklist[0].label', message: 'must not be blank' },
    { field: 'edges[0].from', message: 'must not be null' },
    { field: 'checklistTotal', message: 'A roadmap can have at most 1000 checklist items.' },
  ]
  await edit({ [PUT]: json({ code: 'VALIDATION_FAILED', message: 'Some fields are not valid.', details: { fields } }, 400) })
  press('Save')

  const list = await screen.findByRole('region', { name: 'Refused by the server: 5' })
  expect(within(list).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
    '⚠ Title: must not be blank Nodes: A game.',
    '⚠ Resource 1 url: must be a web address Nodes: Basics.',
    '⚠ Checklist item 1 label: must not be blank Nodes: A game.',
    '⚠ From: must not be null Nodes: Basics, A game.',
    '⚠ A roadmap can have at most 1000 checklist items.',
  ])
  expect(screen.getAllByRole('alert')[0]!.textContent).toBe('Not saved. Some fields are not valid.')
  press('A game')
  expect(screen.getByRole('region', { name: 'Node: A game' }).textContent).toContain('Problem: Title: must not be blank')
})

test('a network failure keeps the edits, and the next try saves them', async () => {
  const { calls } = await edit({ [PUT]: [offline, saved(2)] })
  retitle('Typed')
  press('Save')

  expect((await screen.findByRole('alert')).textContent).toMatch(/server is unavailable/)
  expect(titleField().value).toBe('Typed')
  press('Save')
  await screen.findByText('Saved as version 2.')
  expect(sentBy(calls, 'PUT')[1]).toEqual(sentBy(calls, 'PUT')[0])
})

test('on a conflict the edits stay, and nothing is sent until a choice is made', async () => {
  const { calls } = await edit({ [PUT]: conflict })
  retitle('Mine')
  press('Save')

  await screen.findByRole('button', { name: 'Keep mine' })
  expect(screen.getByRole('alert').textContent).toMatch(/version 5.*cannot be brought back/)
  expect(titleField().value).toBe('Mine')
  expect(calls.filter((call) => call.method !== 'GET')).toHaveLength(1)
})

test('keeping mine saves over their version, sending what it does not have as new', async () => {
  const { calls } = await edit({ [GET]: [json(mineAtFirst), theirs], [PUT]: [conflict, saved(6)] })
  retitle('Mine')
  press('Save')
  fireEvent.click(await screen.findByRole('button', { name: 'Keep mine' }))

  await screen.findByText('Saved as version 6.')
  const again = sentBy(calls, 'PUT')[1] as {
    baseVersionId: string
    nodes: { key: string; title: string; checklist: { key: string | null }[] }[]
    edges: unknown[]
  }
  expect(again.baseVersionId).toBe('v5')
  expect(again.nodes.map(({ key, title }) => [key, title])).toEqual([
    ['new:1', 'Basics'],
    ['n2', 'Mine'],
  ])
  // Their version has this node but not this item.
  expect(again.nodes[1]!.checklist[0]!.key).toBeNull()
  expect(again.edges).toEqual([{ from: 'new:1', to: 'n2' }])
  expect(screen.queryByRole('button', { name: 'Keep mine' })).toBeNull()
})

test('if keeping mine cannot fetch their version, both the edits and the choice remain', async () => {
  await edit({ [GET]: [json(mineAtFirst), offline], [PUT]: conflict })
  retitle('Mine')
  press('Save')
  fireEvent.click(await screen.findByRole('button', { name: 'Keep mine' }))

  await screen.findByText(/server is unavailable/)
  expect(titleField().value).toBe('Mine')
  expect(screen.getByRole('button', { name: 'Keep mine' }).matches(':disabled')).toBe(false)
})

test('loading theirs discards the edits, only after confirmation', async () => {
  const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)
  const { calls } = await edit({ [GET]: [json(mineAtFirst), theirs], [PUT]: conflict })
  retitle('Mine')
  press('Save')
  fireEvent.click(await screen.findByRole('button', { name: 'Load theirs' }))
  expect(titleField().value).toBe('Mine')
  expect(calls.filter((call) => call.method === 'GET')).toHaveLength(1)
  press('Load theirs')

  await screen.findByRole('button', { name: 'Their game' })
  expect(confirm).toHaveBeenCalledTimes(2)
  expect(screen.queryByRole('button', { name: 'Basics' })).toBeNull()
  expect(screen.queryByRole('button', { name: 'Keep mine' })).toBeNull()
})

function signIn() {
  type('Email', 'ann@example.com')
  type('Password', 'correct horse battery')
  press('Sign in')
}

const expired = json({ code: 'UNAUTHORIZED', message: 'x' }, 401)

test('a save without a session asks to sign in over the editor, and keeps the edits', async () => {
  const { calls, onSignedOut } = await edit({ [PUT]: [expired, saved(2)], [LOGIN]: json(ann) })
  retitle('Typed')
  press('Save')
  await screen.findByRole('heading', { name: 'Sign in' })
  expect(titleField().value).toBe('Typed')
  signIn()

  await screen.findByText('Signed in again. Your changes are not saved yet.')
  expect(screen.queryByRole('heading', { name: 'Sign in' })).toBeNull()
  press('Save')
  await screen.findByText('Saved as version 2.')
  expect((sentBy(calls, 'PUT')[1] as { nodes: { title: string }[] }).nodes[1]!.title).toBe('Typed')
  expect(onSignedOut).not.toHaveBeenCalled()
})

test('another account cannot continue the draft', async () => {
  const { calls } = await edit({
    [PUT]: expired,
    [LOGIN]: json({ id: 'u2', username: 'bob' }),
    'POST /api/auth/logout': empty(204),
  })
  press('Save')
  await screen.findByRole('heading', { name: 'Sign in' })
  signIn()

  await screen.findByText('That is a different account. Sign in as ann to keep these changes.')
  await waitFor(() => expect(calls.at(-1)!.path).toBe('/api/auth/logout'))
  expect(screen.getByRole('heading', { name: 'Sign in' })).toBeTruthy()
})

test('keeping mine asks again if their version has moved on since the notice', async () => {
  const newer = json(roadmapDetail({ latestVersionId: 'v7', latestVersionNo: 7 }))
  const { calls } = await edit({ [GET]: [json(mineAtFirst), newer], [PUT]: [conflict, saved(8)] })
  retitle('Mine')
  press('Save')
  fireEvent.click(await screen.findByRole('button', { name: 'Keep mine' }))

  await screen.findByText(/It is now at version 7/)
  expect(sentBy(calls, 'PUT')).toHaveLength(1)
  expect(titleField().value).toBe('Mine')
  press('Keep mine')
  await screen.findByText('Saved as version 8.')
  expect(sentBy(calls, 'PUT')[1]!.baseVersionId).toBe('v7')
})

test('says both things when another account signs in and cannot be signed out again', async () => {
  await edit({ [PUT]: expired, [LOGIN]: json({ id: 'u2', username: 'bob' }), 'POST /api/auth/logout': offline })
  press('Save')
  await screen.findByRole('heading', { name: 'Sign in' })
  signIn()

  await screen.findByText(
    'That is a different account. Sign in as ann to keep these changes. ' +
      'Signing bob out failed, so that account is still signed in on this browser.',
  )
  expect(screen.getByRole('heading', { name: 'Sign in' })).toBeTruthy()
})

const gone = json({ code: 'NOT_FOUND', message: 'No such roadmap.' }, 404)

test('a save refused because another account signed in asks for this one again', async () => {
  const { calls } = await edit({
    [PUT]: [gone, saved(2)],
    'GET /api/me': json({ id: 'u2', username: 'bob' }),
    [LOGIN]: json(ann),
  })
  retitle('Typed')
  press('Save')
  await screen.findByRole('heading', { name: 'Sign in' })
  expect(screen.getByText(/Another account signed in/).textContent).toContain('Sign in as ann to save them.')
  expect(titleField().value).toBe('Typed')
  signIn()
  await screen.findByText('Signed in again. Your changes are not saved yet.')
  press('Save')

  await screen.findByText('Saved as version 2.')
  expect(sentBy(calls, 'PUT')).toHaveLength(2)
})

test('a save the server refuses for another account keeps the draft and asks for this one', async () => {
  const changed = json({ code: 'ACCOUNT_CHANGED', message: 'Another account is signed in.' }, 409)
  const { calls } = await edit({ [PUT]: changed })
  retitle('Typed')
  press('Save')

  await screen.findByRole('heading', { name: 'Sign in' })
  expect(screen.getByText(/Another account signed in/)).toBeTruthy()
  expect(titleField().value).toBe('Typed')
  expect(screen.queryByText(/changed somewhere else/)).toBeNull()
  expect(calls.find((call) => call.method === 'PUT')!.headers['X-Account-Id']).toBe('u1')
})

test.each([
  ['the same account is signed in', json(ann)],
  ['the account cannot be checked', offline],
])('a roadmap that is gone is reported as such when %s', async (_name, who) => {
  await edit({ [PUT]: gone, 'GET /api/me': who })
  press('Save')

  expect((await screen.findByRole('alert')).textContent).toBe('Not saved. No such roadmap.')
  expect(screen.queryByRole('heading', { name: 'Sign in' })).toBeNull()
})

test('the sign-in request goes away once a save succeeds, for example after signing in elsewhere', async () => {
  await edit({ [PUT]: [expired, saved(2)] })
  retitle('Typed')
  press('Save')
  await screen.findByRole('heading', { name: 'Sign in' })
  press('Save')

  await screen.findByText('Saved as version 2.')
  expect(screen.queryByRole('heading', { name: 'Sign in' })).toBeNull()
  expect(screen.queryByText(/Your session ended/)).toBeNull()
})
