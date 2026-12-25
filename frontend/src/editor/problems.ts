import type { ApiFailure } from '../api'
import { titleOf, type Draft, type DraftEdge } from './draft'
import { validate, type GraphFailure } from './gates'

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

/** "resources[0].url" reads as "resource 1 url". */
function fieldName(path: string): string {
  return path
    .replace(/^(nodes|edges)\[\d+\]\.?/, '')
    .replace(/checklist\[(\d+)\]\.?/, (_, i) => `checklist item ${Number(i) + 1} `)
    .replace(/resources\[(\d+)\]\.?/, (_, i) => `resource ${Number(i) + 1} `)
    .trim()
}

/**
 * The server's reasons for refusing a save, each with the nodes it concerns: a graph failure names their keys, and a
 * field failure names their place in what was sent.
 */
export function serverProblems(failure: ApiFailure, sent: { nodes: { key: string }[]; edges: DraftEdge[] }): Problem[] {
  const { failures, fields } = failure.details as {
    failures?: GraphFailure[]
    fields?: { field: string; message: string }[]
  }
  if (Array.isArray(failures)) return failures.map(({ message, nodeKeys }) => ({ message, nodeKeys }))
  if (!Array.isArray(fields)) return []
  return fields.map(({ field, message }) => {
    const [, list, index] = /^(nodes|edges)\[(\d+)\]/.exec(field) ?? []
    const node = list === 'nodes' ? sent.nodes[Number(index)] : undefined
    const edge = list === 'edges' ? sent.edges[Number(index)] : undefined
    // A rule about the whole draft has a message that stands on its own.
    const name = list ? fieldName(field) : ''
    return {
      message: name === '' ? message : `${name.charAt(0).toUpperCase()}${name.slice(1)}: ${message}`,
      nodeKeys: node ? [node.key] : edge ? [edge.from, edge.to] : [],
    }
  })
}
