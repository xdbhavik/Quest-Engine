import { expect, test } from 'vitest'
import { fromVersion, reduce, toRequest, type Change } from './draft'
import { roadmapDetail } from './testData'

const start = () => fromVersion(roadmapDetail().latestVersion)
const apply = (...changes: Change[]) => changes.reduce(reduce, start())

test('removing a node removes its links', () => {
  const draft = apply({ type: 'removeNode', key: 'n1' })
  expect(draft.nodes.map((node) => node.key)).toEqual(['n2'])
  expect(draft.edges).toEqual([])
})

test('a link is added once, and never from a node to itself', () => {
  const draft = apply({ type: 'addEdge', from: 'n1', to: 'n2' }, { type: 'addEdge', from: 'n1', to: 'n1' })
  expect(draft.edges).toEqual([{ from: 'n1', to: 'n2' }])
})

test('the request names only the fields the server knows', () => {
  const draft = apply({ type: 'addNode', key: 'new:1' }, { type: 'change', key: 'new:1', patch: { tier: NaN } })
  const body = JSON.parse(JSON.stringify(toRequest('v1', draft)))

  expect(Object.keys(body)).toEqual(['baseVersionId', 'nodes', 'edges'])
  expect(body.nodes[2]).toEqual({
    key: 'new:1',
    title: '',
    description: null,
    tier: null,
    estimatedMinutes: 30,
    requiredGoal: false,
    position: null,
    checklist: [],
    resources: [],
  })
})

test('a stored position is sent back', () => {
  const draft = start()
  draft.nodes[0]!.position = { x: 3, y: 4 }
  expect(toRequest('v1', draft).nodes[0]!.position).toEqual({ x: 3, y: 4 })
})
