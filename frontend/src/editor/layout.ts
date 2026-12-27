import { Graph as DagreGraph, layout as arrange } from '@dagrejs/dagre'
import { LIMITS } from './gates'
import { COLUMN_GAP, NODE_SIZE, ROW_GAP, type Size } from './nodeSize'

/** Where the nodes of a graph go, left to right by prerequisite (decision: Dagre, task 1.11.3). Run in a worker. */

export { NODE_HEIGHT, NODE_WIDTH } from './nodeSize'

export interface Graph {
  nodes: { key: string }[]
  edges: { from: string; to: string }[]
}

export interface Point {
  x: number
  y: number
}

export interface Layout {
  places: Map<string, Point>
  /** The points a link passes through, by `linkKey`. A link without any is drawn straight. */
  routes: Map<string, Point[]>
  width: number
  height: number
}

export const linkKey = (from: string, to: string) => `${from} ${to}`

export function layout(graph: Graph, size: Size = NODE_SIZE): Layout {
  if (graph.nodes.length > LIMITS.maxNodes || graph.edges.length > LIMITS.maxEdges) return columns(graph, size)

  const dagre = new DagreGraph()
  dagre.setGraph({ rankdir: 'LR', nodesep: ROW_GAP, ranksep: COLUMN_GAP })
  dagre.setDefaultEdgeLabel(() => ({}))
  for (const node of graph.nodes) dagre.setNode(node.key, { ...size })
  // A draft may name a missing node or link one to itself. Neither places anything.
  const links = graph.edges.filter((edge) => edge.from !== edge.to && dagre.hasNode(edge.from) && dagre.hasNode(edge.to))
  for (const edge of links) dagre.setEdge(edge.from, edge.to)
  arrange(dagre)

  const places = new Map<string, Point>()
  let width = 0
  let height = 0
  for (const node of graph.nodes) {
    // Dagre answers with centres.
    const centre = dagre.node(node.key)
    const x = centre.x! - size.width / 2
    const y = centre.y! - size.height / 2
    places.set(node.key, { x, y })
    width = Math.max(width, x + size.width)
    height = Math.max(height, y + size.height)
  }
  const routes = new Map<string, Point[]>()
  for (const edge of links) {
    const points = dagre.edge(edge.from, edge.to).points
    if (points) routes.set(linkKey(edge.from, edge.to), points)
  }
  return { places, routes, width, height }
}

/** What the worker answers: null if the graph could not be placed. */
export function answer({ graph, size }: { graph: Graph; size: Size }): Layout | null {
  try {
    return layout(graph, size)
  } catch {
    return null
  }
}

/**
 * Columns by prerequisite depth, for a draft over the server's limits. It cannot be saved, and Dagre overflows the stack
 * on a long enough chain. A draft may hold a cycle, so links that close one are ignored for placing.
 */
function columns(draft: Graph, size: Size): Layout {
  const next = new Map<string, string[]>(draft.nodes.map((node) => [node.key, []]))
  for (const edge of draft.edges) {
    if (next.has(edge.to)) next.get(edge.from)?.push(edge.to)
  }

  // Depth-first without recursion. A link back to a node still on the path closes a cycle.
  const state = new Map<string, 'open' | 'done'>()
  const finished: string[] = []
  const forward = new Map<string, string[]>(draft.nodes.map((node) => [node.key, []]))
  for (const root of next.keys()) {
    if (state.has(root)) continue
    state.set(root, 'open')
    const path = [{ key: root, at: 0 }]
    while (path.length > 0) {
      const visit = path[path.length - 1]!
      const target = next.get(visit.key)![visit.at++]
      if (target === undefined) {
        state.set(visit.key, 'done')
        finished.push(visit.key)
        path.pop()
      } else if (state.get(target) !== 'open') {
        forward.get(visit.key)!.push(target)
        if (!state.has(target)) {
          state.set(target, 'open')
          path.push({ key: target, at: 0 })
        }
      }
    }
  }

  // Nodes finish after everything they lead to, so the reverse order is topological.
  const depth = new Map<string, number>()
  for (const key of finished.reverse()) {
    const own = depth.get(key) ?? 0
    depth.set(key, own)
    for (const target of forward.get(key)!) depth.set(target, Math.max(depth.get(target) ?? 0, own + 1))
  }

  const places = new Map<string, { x: number; y: number }>()
  const rows: number[] = []
  for (const node of draft.nodes) {
    const column = depth.get(node.key)!
    const row = rows[column] ?? 0
    rows[column] = row + 1
    places.set(node.key, { x: column * (size.width + COLUMN_GAP), y: row * (size.height + ROW_GAP) })
  }
  return {
    places,
    routes: new Map(),
    width: Math.max(0, rows.length * (size.width + COLUMN_GAP) - COLUMN_GAP),
    height: Math.max(0, ...Array.from(rows, (count) => (count ?? 0) * (size.height + ROW_GAP) - ROW_GAP)),
  }
}
