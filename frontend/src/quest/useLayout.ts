import { useEffect, useState } from 'react'
import type { Graph, Layout } from '../editor/layout'
import type { Size } from '../editor/nodeSize'

/**
 * The places of a graph's nodes, worked out in a worker. Null until the first answer. After a change the last answer
 * stays until the new one comes, and an answer for an earlier graph is ignored.
 */
export function useLayout(nodes: Graph['nodes'], edges: Graph['edges'], size: Size) {
  // Only what places nodes, so that typing a title does not place the graph again.
  const asked = JSON.stringify({
    graph: { nodes: nodes.map(({ key }) => ({ key })), edges: edges.map(({ from, to }) => ({ from, to })) },
    size,
  })
  const [found, setFound] = useState<{ layout: Layout | null; failed: boolean }>({ layout: null, failed: false })

  useEffect(() => {
    let current = true
    let worker: Worker | undefined
    const answered = (layout: Layout | null) => {
      if (current) setFound({ layout, failed: layout === null })
      worker?.terminate()
    }
    try {
      worker = new Worker(new URL('./layout.worker.ts', import.meta.url), { type: 'module' })
      worker.onmessage = (event: MessageEvent<Layout | null>) => answered(event.data)
      worker.onerror = () => answered(null)
      worker.postMessage(JSON.parse(asked))
    } catch {
      answered(null)
    }
    return () => {
      current = false
      worker?.terminate()
    }
  }, [asked])

  return found
}
