import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { fakeServer, json, offline } from '../testServer'
import { RoadmapPage } from './RoadmapPage'
import { ann, nodeView, roadmapDetail } from './testData'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

function open(answer: Parameters<typeof fakeServer>[0][string], onSignedOut = vi.fn()) {
  fakeServer({ 'GET /api/roadmaps/aaaa': answer })
  return render(<RoadmapPage id="aaaa" me={ann} onSignedOut={onSignedOut} />)
}

test('the owner turns edit mode on and off', async () => {
  open(json(roadmapDetail()))
  const toggle = await screen.findByRole('button', { name: 'Edit mode: off' })
  expect(toggle.getAttribute('aria-pressed')).toBe('false')
  fireEvent.click(toggle)

  expect(screen.getByRole('button', { name: 'Edit mode: on' }).getAttribute('aria-pressed')).toBe('true')
})

test('edit mode lists what the server would refuse, naming the nodes', async () => {
  const version = { id: 'v1', versionNo: 1, nodes: [nodeView('n1', 'Basics'), nodeView('n2', 'A game')], edges: [] }
  open(json(roadmapDetail({ latestVersion: version })))
  fireEvent.click(await screen.findByRole('button', { name: 'Edit mode: off' }))

  expect(screen.getByRole('heading', { name: 'Problems: 1' })).toBeTruthy()
  expect(screen.getByText(/Mark at least one final node.*Nodes: Basics, A game\./)).toBeTruthy()
})

test('a roadmap that may not be edited has no toggle', async () => {
  open(json(roadmapDetail({ editable: false })))

  await screen.findByRole('heading', { name: 'Learn C++' })
  expect(screen.queryByRole('button', { name: /Edit mode/ })).toBeNull()
})

test('says in words what the diagram draws', async () => {
  open(json(roadmapDetail()))

  await screen.findByRole('img', { name: /2 nodes and 1 prerequisite links/ })
  expect(screen.getByText('Needs: Basics')).toBeTruthy()
  expect(screen.getByText('30 minutes, tier 1, required goal')).toBeTruthy()
})

test('markup in any text is shown, not run', async () => {
  const markup = '<img src=x onerror=alert(1)>'
  const view = open(
    json(
      roadmapDetail({
        title: markup,
        goalText: markup,
        latestVersion: { id: 'v1', versionNo: 1, nodes: [nodeView('n1', markup, { description: markup })], edges: [] },
      }),
    ),
  )

  await screen.findByRole('heading', { level: 2, name: markup })
  expect(view.container.querySelector('img')).toBeNull()
  expect(screen.getAllByText(markup, { exact: false }).length).toBeGreaterThan(3)
})

test.each([
  ['a missing roadmap', json({ code: 'NOT_FOUND', message: 'The requested resource was not found.' }, 404), /not found/],
  ['a server that is down', offline, /unavailable/],
])('reports %s', async (_name, answer, shown) => {
  open(answer)

  expect((await screen.findByRole('alert')).textContent).toMatch(shown)
})

test('goes back to signing in without a session', async () => {
  const onSignedOut = vi.fn()
  open(json({ code: 'UNAUTHORIZED', message: 'x' }, 401), onSignedOut)

  await waitFor(() => expect(onSignedOut).toHaveBeenCalled())
})
