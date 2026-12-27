import type { EnrollmentDetail, NodeState } from '../api'

/*
 * What a change is expected to do, shown before the server answers (§12). Only the node itself and what it directly
 * unlocks are predicted; XP, the pace and the quest's status wait for the server.
 */

export function completed(detail: EnrollmentDetail, key: string): EnrollmentDetail {
  const states = new Map<string, NodeState>(detail.nodes.map((node) => [node.key, node.state]))
  states.set(key, 'COMPLETED')
  const met = (from: string) => states.get(from) === 'COMPLETED' || states.get(from) === 'CREDITED'
  const unlocked = new Set(
    detail.edges
      .filter((edge) => edge.from === key && states.get(edge.to) === 'LOCKED')
      .map((edge) => edge.to)
      .filter((to) => detail.edges.every((edge) => edge.to !== to || met(edge.from))),
  )
  return {
    ...detail,
    nodes: detail.nodes.map((node) => {
      if (node.key === key) return { ...node, state: 'COMPLETED' }
      return unlocked.has(node.key) ? { ...node, state: 'AVAILABLE' } : node
    }),
  }
}

export function ticked(detail: EnrollmentDetail, itemKey: string, done: boolean): EnrollmentDetail {
  return {
    ...detail,
    nodes: detail.nodes.map((node) => ({
      ...node,
      checklist: node.checklist.map((item) => (item.key === itemKey ? { ...item, done } : item)),
    })),
  }
}
