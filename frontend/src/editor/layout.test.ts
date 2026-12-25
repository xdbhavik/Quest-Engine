import { expect, test } from 'vitest'
import { fromVersion, type Draft } from './draft'
import { layout, NODE_WIDTH } from './layout'
import { nodeView } from './testData'

function draft(keys: string[], links: [string, string][]): Draft {
  return fromVersion({
    id: 'v',
    versionNo: 1,
    nodes: keys.map((key) => nodeView(key, key)),
    edges: links.map(([from, to]) => ({ from, to })),
  })
}

function columns(graph: Draft) {
  const { places } = layout(graph)
  return graph.nodes.map((node) => places.get(node.key)!.x / (NODE_WIDTH + 60))
}

test('puts each node after its longest chain of prerequisites', () => {
  expect(columns(draft(['c', 'a', 'b'], [['a', 'b'], ['b', 'c'], ['a', 'c']]))).toEqual([2, 0, 1])
})

test('places every node of a draft with a cycle, a self link or a missing end', () => {
  const graph = draft(['a', 'b', 'c'], [['a', 'b'], ['b', 'c'], ['c', 'a'], ['a', 'a'], ['a', 'gone']])
  expect(columns(graph)).toEqual([0, 1, 2])
})

test('gives nodes of one column their own rows', () => {
  const { places, height } = layout(draft(['a', 'b'], []))
  expect(places.get('a')!.y).not.toBe(places.get('b')!.y)
  expect(height).toBeGreaterThan(places.get('b')!.y)
})

test('copes with a long chain', () => {
  const keys = Array.from({ length: 20000 }, (_, i) => `n${i}`)
  const links = keys.slice(1).map((key, i): [string, string] => [keys[i]!, key])
  expect(columns(draft(keys, links)).at(-1)).toBe(19999)
})
