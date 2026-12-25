import { titleOf, type Draft } from './draft'
import { validate } from './gates'

export interface Problem {
  message: string
  nodeKeys: string[]
}

/** What the server would refuse in the shape of the graph. These never stop a save: the server decides. */
export function problemsOf(draft: Draft): Problem[] {
  return validate(draft.nodes, draft.edges)
}

export function namesOf(draft: Draft, nodeKeys: string[]): string {
  const titles = new Map(draft.nodes.map((node) => [node.key, titleOf(node)]))
  return nodeKeys.flatMap((key) => titles.get(key) ?? []).join(', ')
}
