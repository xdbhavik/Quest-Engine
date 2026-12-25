// @vitest-environment node
import { readFileSync } from 'node:fs'
import { expect, test } from 'vitest'
import { LIMITS, validate, type GateNode, type GraphFailure } from './gates'

interface Case {
  name: string
  limits?: typeof LIMITS
  nodes: GateNode[]
  edges: [string, string][]
  failures: GraphFailure[]
}

// The same file the server's GraphCasesTest reads.
const file = JSON.parse(
  readFileSync(new URL('../../../backend/app/src/test/resources/graph-cases.json', import.meta.url), 'utf8'),
) as { limits: typeof LIMITS; cases: Case[] }

test('uses the limits the server is configured with', () => {
  expect(LIMITS).toEqual(file.limits)
})

test.each(file.cases)('agrees with the server on $name', ({ nodes, edges, failures, limits }) => {
  const links = edges.map(([from, to]) => ({ from, to }))
  expect(validate(nodes, links, limits ?? file.limits)).toEqual(failures)
})

test('copes with a long cycle', () => {
  const nodes = Array.from({ length: 20000 }, (_, i) => ({ key: `n${i}`, requiredGoal: false }))
  const edges = nodes.map((node, i) => ({ from: node.key, to: nodes[(i + 1) % nodes.length]!.key }))
  const [first] = validate(nodes, edges, { maxNodes: 30000, maxEdges: 30000 })
  expect(first!.code).toBe('CYCLE')
  expect(first!.nodeKeys).toHaveLength(20000)
})
