import type { NodeView, ResourceView, VersionView } from '../api'

/** The graph as the editor holds it. A new node or checklist item has no key from the server yet. */

/** Tells the entries of a list apart on screen, so that they keep their place when moved. Never sent. */
let lastUid = 0
export const newUid = () => ++lastUid

export interface DraftItem {
  uid: number
  key: string | null
  label: string
  estimatedMinutes: number
}

export type DraftResource = ResourceView & { uid: number }

export interface DraftNode {
  key: string
  title: string
  description: string
  tier: number
  estimatedMinutes: number
  requiredGoal: boolean
  /** Not edited yet. A stored one is sent back as it is. */
  position: NodeView['position']
  checklist: DraftItem[]
  resources: DraftResource[]
}

export interface DraftEdge {
  from: string
  to: string
}

export interface Draft {
  nodes: DraftNode[]
  edges: DraftEdge[]
}

export function fromVersion(version: VersionView | null): Draft {
  return {
    nodes: (version?.nodes ?? []).map((node) => ({
      key: node.key,
      title: node.title,
      description: node.description ?? '',
      tier: node.tier,
      estimatedMinutes: node.estimatedMinutes,
      requiredGoal: node.requiredGoal,
      position: node.position,
      checklist: node.checklist.map((item) => ({ ...item, uid: newUid() })),
      resources: node.resources.map((resource) => ({ ...resource, uid: newUid() })),
    })),
    edges: (version?.edges ?? []).map((edge) => ({ from: edge.from, to: edge.to })),
  }
}

export type Change =
  | { type: 'load'; draft: Draft }
  | { type: 'addNode'; key: string }
  | { type: 'change'; key: string; patch: Partial<Omit<DraftNode, 'key'>> }
  | { type: 'removeNode'; key: string }
  | { type: 'addEdge'; from: string; to: string }
  | { type: 'removeEdge'; from: string; to: string }

/** Every edit goes through here, whether it came from a form or the pointer. */
export function reduce(draft: Draft, change: Change): Draft {
  switch (change.type) {
    case 'load':
      return change.draft
    case 'addNode':
      return {
        ...draft,
        nodes: [
          ...draft.nodes,
          {
            key: change.key,
            title: '',
            description: '',
            tier: 1,
            estimatedMinutes: 30,
            requiredGoal: false,
            position: null,
            checklist: [],
            resources: [],
          },
        ],
      }
    case 'change':
      return {
        ...draft,
        nodes: draft.nodes.map((node) => (node.key === change.key ? { ...node, ...change.patch } : node)),
      }
    case 'removeNode':
      return {
        nodes: draft.nodes.filter((node) => node.key !== change.key),
        edges: draft.edges.filter((edge) => edge.from !== change.key && edge.to !== change.key),
      }
    case 'addEdge': {
      const { from, to } = change
      if (from === to || draft.edges.some((edge) => edge.from === from && edge.to === to)) return draft
      return { ...draft, edges: [...draft.edges, { from, to }] }
    }
    case 'removeEdge':
      return { ...draft, edges: draft.edges.filter((edge) => edge.from !== change.from || edge.to !== change.to) }
  }
}

/**
 * The draft made fit to save over a version it was not started from. A node or checklist item whose key that version
 * does not have is sent as a new one.
 */
export function rebase(draft: Draft, onto: VersionView | null, newKey: () => string) {
  const known = new Map(
    (onto?.nodes ?? []).map((node) => [node.key, new Set(node.checklist.map((item) => item.key))]),
  )
  const renamed = new Map<string, string>()
  const nodes = draft.nodes.map((node) => {
    const items = known.get(node.key)
    const key = items || node.key.startsWith('new:') ? node.key : newKey()
    if (key !== node.key) renamed.set(node.key, key)
    return {
      ...node,
      key,
      checklist: node.checklist.map((item) => (item.key && !items?.has(item.key) ? { ...item, key: null } : item)),
    }
  })
  const keyOf = (key: string) => renamed.get(key) ?? key
  const edges = draft.edges.map(({ from, to }) => ({ from: keyOf(from), to: keyOf(to) }))
  return { draft: { nodes, edges }, renamed }
}

/** The body of a draft save. The server refuses fields it does not know, so each one is named. */
export function toRequest(baseVersionId: string | null, draft: Draft) {
  return {
    baseVersionId,
    nodes: draft.nodes.map((node) => ({
      key: node.key,
      title: node.title,
      description: node.description === '' ? null : node.description,
      // An emptied number field is NaN, which is sent as null and refused by name.
      tier: node.tier,
      estimatedMinutes: node.estimatedMinutes,
      requiredGoal: node.requiredGoal,
      position: node.position,
      checklist: node.checklist.map(({ key, label, estimatedMinutes }) => ({ key, label, estimatedMinutes })),
      resources: node.resources.map(({ kind, url, title, cost, language, level }) => ({
        kind,
        url,
        title,
        cost,
        language,
        level,
      })),
    })),
    edges: draft.edges,
  }
}

/** Whether two drafts would save the same thing. */
export function sameGraph(a: Draft, b: Draft): boolean {
  return JSON.stringify(toRequest(null, a)) === JSON.stringify(toRequest(null, b))
}

export function titleOf(node: DraftNode): string {
  return node.title.trim() === '' ? 'Untitled node' : node.title
}
