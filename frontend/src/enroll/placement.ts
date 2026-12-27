import type { PlacementQuestion, StartingLevel, VersionView } from '../api'

/*
 * What may be asked and confirmed when enrolling (decision C3). This mirrors the server's rules, which decide: a node is
 * credited if its question is reached by the declared level, it is not a required goal and all its prerequisites are
 * confirmed too.
 */

const levels: StartingLevel[] = ['BEGINNER', 'INTERMEDIATE', 'ADVANCED']

type Edges = VersionView['edges']

export function ready(key: string, confirmed: ReadonlySet<string>, edges: Edges): boolean {
  return edges.every((edge) => edge.to !== key || confirmed.has(edge.from))
}

/** The questions that can lead to credit at this level, each after those it depends on. */
export function askable(version: VersionView, questions: PlacementQuestion[], level: StartingLevel) {
  const goals = new Set(version.nodes.filter((node) => node.requiredGoal).map((node) => node.key))
  let waiting = questions.filter(
    (each) => levels.indexOf(each.from) <= levels.indexOf(level) && !goals.has(each.nodeKey),
  )
  const found: PlacementQuestion[] = []
  const reached = new Set<string>()
  let more = true
  while (more) {
    const next = waiting.filter((each) => ready(each.nodeKey, reached, version.edges))
    next.forEach((each) => reached.add(each.nodeKey))
    found.push(...next)
    waiting = waiting.filter((each) => !reached.has(each.nodeKey))
    more = next.length > 0
  }
  return found
}

/** The confirmed keys that still count: asked, and with every prerequisite counting too. */
export function counted(
  asked: PlacementQuestion[],
  confirmed: ReadonlySet<string>,
  edges: Edges,
): Set<string> {
  const kept = new Set<string>()
  for (const { nodeKey } of asked) {
    if (confirmed.has(nodeKey) && ready(nodeKey, kept, edges)) kept.add(nodeKey)
  }
  return kept
}
