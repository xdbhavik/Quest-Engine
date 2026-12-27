import { act, cleanup, render } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { GraphCanvas } from '../editor/GraphCanvas'
import { fromVersion } from '../editor/draft'
import { answer, layout } from '../editor/layout'
import { NODE_SIZE } from '../editor/nodeSize'
import { nodeView } from '../editor/testData'

/** A worker the test answers by hand. */
class HeldWorker {
  static made: HeldWorker[] = []
  onmessage: ((event: { data: unknown }) => void) | null = null
  onerror: (() => void) | null = null
  asked: unknown
  terminated = false
  constructor() {
    HeldWorker.made.push(this)
  }
  postMessage(asked: unknown) {
    this.asked = asked
  }
  terminate() {
    this.terminated = true
  }
  reply() {
    act(() => this.onmessage!({ data: answer(this.asked as Parameters<typeof answer>[0]) }))
  }
}

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  HeldWorker.made = []
})

const draft = (keys: string[]) =>
  fromVersion({ id: 'v', versionNo: 1, nodes: keys.map((key) => nodeView(key, key)), edges: [] })

test('says the diagram is being drawn until the worker answers', () => {
  vi.stubGlobal('Worker', HeldWorker)
  const view = render(<GraphCanvas draft={draft(['a'])} />)
  expect(view.container.textContent).toContain('Drawing the diagram')

  HeldWorker.made[0]!.reply()

  expect(view.container.querySelector('g[data-key="a"]')).not.toBeNull()
})

test('ignores the answer for a graph that has since changed', () => {
  vi.stubGlobal('Worker', HeldWorker)
  const view = render(<GraphCanvas draft={draft(['a'])} />)
  view.rerender(<GraphCanvas draft={draft(['b'])} />)
  const [first, second] = HeldWorker.made
  expect(first!.terminated).toBe(true)

  second!.reply()
  first!.reply()

  expect(view.container.querySelector('g[data-key="b"]')).not.toBeNull()
  expect(view.container.querySelector('g[data-key="a"]')).toBeNull()
})

test.each([
  ['answers that it could not place the graph', (worker: HeldWorker) => act(() => worker.onmessage!({ data: null }))],
  ['fails', (worker: HeldWorker) => act(() => worker.onerror!())],
])('says the diagram could not be drawn when the worker %s', (_name, end) => {
  vi.stubGlobal('Worker', HeldWorker)
  const view = render(<GraphCanvas draft={draft(['a'])} />)

  end(HeldWorker.made[0]!)

  expect(view.container.textContent).toContain('could not be drawn')
})

test('says so too when no worker can be started', () => {
  vi.stubGlobal('Worker', undefined)
  const view = render(<GraphCanvas draft={draft(['a'])} />)

  expect(view.container.textContent).toContain('could not be drawn')
})

test('places 200 nodes and 1,000 links without two nodes on one spot', () => {
  const nodes = Array.from({ length: 200 }, (_, i) => ({ key: `n${i}` }))
  // Every link to the next node, then to the one after, and so on, up to exactly 1,000.
  const edges: { from: string; to: string }[] = []
  for (let step = 1; edges.length < 1000; step++) {
    for (let i = 0; i + step < 200 && edges.length < 1000; i++) edges.push({ from: `n${i}`, to: `n${i + step}` })
  }

  const started = performance.now()
  const { places, routes } = layout({ nodes, edges }, NODE_SIZE)
  console.log(`layout of 200 nodes and 1,000 links: ${Math.round(performance.now() - started)} ms`)

  expect(routes.size).toBe(1000)
  expect(new Set([...places.values()].map((at) => `${at.x} ${at.y}`)).size).toBe(200)
})
