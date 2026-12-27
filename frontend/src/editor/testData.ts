import type { NodeView, RoadmapDetail } from '../api'

export const ann = { id: 'u1', username: 'ann' }

export function nodeView(key: string, title: string, changes: Partial<NodeView> = {}): NodeView {
  return {
    key,
    title,
    description: null,
    tier: 1,
    estimatedMinutes: 30,
    requiredGoal: false,
    position: null,
    checklist: [],
    resources: [],
    ...changes,
  }
}

/** Two nodes, the second a required goal that needs the first. */
export function roadmapDetail(changes: Partial<RoadmapDetail> = {}): RoadmapDetail {
  return {
    id: 'aaaa',
    title: 'Learn C++',
    goalText: null,
    visibility: 'PRIVATE',
    latestVersionId: 'v1',
    latestVersionNo: 1,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
    editable: true,
    placement: [],
    latestVersion: {
      id: 'v1',
      versionNo: 1,
      nodes: [nodeView('n1', 'Basics'), nodeView('n2', 'A game', { requiredGoal: true })],
      edges: [{ from: 'n1', to: 'n2' }],
    },
    ...changes,
  }
}
