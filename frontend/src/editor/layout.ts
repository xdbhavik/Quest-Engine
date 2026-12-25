import type { Draft } from './draft'

/**
 * Columns by prerequisite depth. A draft may hold a cycle while it is being built, so links that close one are ignored
 * for placing. Task 1.11.3 replaces this.
 */

export const NODE_WIDTH = 180
export const NODE_HEIGHT = 56
const COLUMN_GAP = 60
const ROW_GAP = 20

export interface Layout {
  places: Map<string, { x: number; y: number }>
  width: number
  height: number
}

export function layout(draft: Draft): Layout {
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
    places.set(node.key, { x: column * (NODE_WIDTH + COLUMN_GAP), y: row * (NODE_HEIGHT + ROW_GAP) })
  }
  return {
    places,
    width: Math.max(0, rows.length * (NODE_WIDTH + COLUMN_GAP) - COLUMN_GAP),
    height: Math.max(0, ...Array.from(rows, (count) => (count ?? 0) * (NODE_HEIGHT + ROW_GAP) - ROW_GAP)),
  }
}
