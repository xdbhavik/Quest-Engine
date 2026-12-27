import type { EnrollmentDetail, QuestNode } from '../api'

export function questNode(key: string, title: string, changes: Partial<QuestNode> = {}): QuestNode {
  return {
    key,
    title,
    description: null,
    tier: 1,
    estimatedMinutes: 30,
    requiredGoal: false,
    xpValue: 6,
    state: 'AVAILABLE',
    prerequisiteReopened: false,
    checklist: [],
    resourceFit: 'NONE_LISTED',
    resources: [],
    ...changes,
  }
}

/** Two steps, the second a required goal that needs the first. */
export function enrollmentDetail(changes: Partial<EnrollmentDetail> = {}): EnrollmentDetail {
  return {
    id: 'e1',
    roadmapId: 'aaaa',
    versionId: 'v1',
    versionNo: 1,
    status: 'ACTIVE',
    startedAt: '2026-01-01T00:00:00Z',
    targetDate: null,
    dailyMinutes: 60,
    title: 'Learn C++',
    nodes: [questNode('n1', 'Basics'), questNode('n2', 'A game', { requiredGoal: true, state: 'LOCKED' })],
    edges: [{ from: 'n1', to: 'n2' }],
    criticalPath: ['n1', 'n2'],
    pace: {
      dailyMinutes: 60,
      requiredMinutes: 60,
      availableMinutes: null,
      shortfallMinutes: 0,
      finishDate: '2026-01-01',
      earliestDate: null,
      goalsThatFit: [],
      schedule: [],
    },
    ...changes,
  }
}
