import type { EnrollmentDetail, NodeState, QuestNode } from '../api'

export const stateNames: Record<NodeState, string> = {
  LOCKED: 'Locked',
  AVAILABLE: 'Available',
  IN_PROGRESS: 'In progress',
  COMPLETED: 'Completed',
  CREDITED: 'Already known',
}

/** Every node after those it needs, otherwise in the order given. */
export function inOrder(nodes: QuestNode[], edges: EnrollmentDetail['edges']): QuestNode[] {
  const found: QuestNode[] = []
  const placed = new Set<string>()
  let waiting = nodes
  while (waiting.length > 0) {
    const next = waiting.find((node) => edges.every((edge) => edge.to !== node.key || placed.has(edge.from)))
    // A saved version has no cycle. If one did, the rest is still listed.
    if (!next) return [...found, ...waiting]
    found.push(next)
    placed.add(next.key)
    waiting = waiting.filter((node) => node !== next)
  }
  return found
}

export function needs(detail: EnrollmentDetail, key: string): QuestNode[] {
  const before = new Set(detail.edges.filter((edge) => edge.to === key).map((edge) => edge.from))
  return detail.nodes.filter((node) => before.has(node.key))
}

/** Whether the enrollment can still be worked on. A completed one has optional steps left. */
export function live(detail: EnrollmentDetail): boolean {
  return detail.status === 'ACTIVE' || detail.status === 'COMPLETED'
}
