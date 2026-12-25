/**
 * The server's graph gates (GraphValidator, project plan section 6.1) for instant feedback. The server stays
 * authoritative. Change both together: they are held to the same cases in graph-cases.json.
 */

/** The configured server limits (quest-engine.graph). */
export const LIMITS = { maxNodes: 200, maxEdges: 1000 }

export interface GateNode {
  key: string
  requiredGoal: boolean
  prerequisiteMode?: string
}

export interface GateEdge {
  from: string
  to: string
}

export interface GraphFailure {
  code: string
  nodeKeys: string[]
  message: string
}

/** Failures are listed in this order. */
const CODES = [
  'CYCLE',
  'NO_TERMINAL_GOAL',
  'NO_PATH_TO_GOAL',
  'MISSING_ENDPOINT',
  'DUPLICATE_EDGE',
  'SELF_EDGE',
  'DUPLICATE_NODE_KEY',
  'UNSUPPORTED_PREREQUISITE_MODE',
  'TOO_MANY_NODES',
  'TOO_MANY_EDGES',
]

// By UTF-16 units, as Java compares strings.
const compare = (a: string, b: string) => (a < b ? -1 : a > b ? 1 : 0)

function compareKeys(a: string[], b: string[]): number {
  for (let i = 0; i < Math.min(a.length, b.length); i++) {
    const order = compare(a[i]!, b[i]!)
    if (order !== 0) return order
  }
  return a.length - b.length
}

/** Tarjan's algorithm with its own stack. Returns the groups of nodes that can all reach each other. */
function cycles(keys: string[], successors: Map<string, Set<string>>): string[][] {
  const index = new Map<string, number>()
  const low = new Map<string, number>()
  const open: string[] = []
  const isOpen = new Set<string>()
  const groups: string[][] = []
  for (const root of keys) {
    if (index.has(root)) continue
    const path: { key: string; next: string[]; at: number }[] = []
    const enter = (key: string) => {
      low.set(key, index.size)
      index.set(key, index.size)
      open.push(key)
      isOpen.add(key)
      path.push({ key, next: [...successors.get(key)!].sort(compare), at: 0 })
    }
    enter(root)
    while (path.length > 0) {
      const visit = path[path.length - 1]!
      const { key } = visit
      const next = visit.next[visit.at++]
      if (next !== undefined) {
        if (!index.has(next)) enter(next)
        else if (isOpen.has(next)) low.set(key, Math.min(low.get(key)!, index.get(next)!))
        continue
      }
      path.pop()
      const parent = path[path.length - 1]
      if (parent) low.set(parent.key, Math.min(low.get(parent.key)!, low.get(key)!))
      if (low.get(key) === index.get(key)) {
        const group: string[] = []
        let member: string
        do {
          member = open.pop()!
          isOpen.delete(member)
          group.push(member)
        } while (member !== key)
        if (group.length > 1) groups.push(group.sort(compare))
      }
    }
  }
  return groups
}

export function validate(nodes: GateNode[], edges: GateEdge[], limits = LIMITS): GraphFailure[] {
  const failures: GraphFailure[] = []
  const add = (code: string, nodeKeys: string[], message: string) => failures.push({ code, nodeKeys, message })

  // Nodes that share a key are one node here. Self links and links with a missing end are left out.
  const keys = [...new Set(nodes.map((node) => node.key))].sort(compare)
  const successors = new Map(keys.map((key) => [key, new Set<string>()]))
  const predecessors = new Map(keys.map((key) => [key, new Set<string>()]))
  for (const { from, to } of edges) {
    if (from === to || !successors.has(from) || !successors.has(to)) continue
    successors.get(from)!.add(to)
    predecessors.get(to)!.add(from)
  }

  for (const cycle of cycles(keys, successors)) {
    add('CYCLE', cycle, 'These nodes depend on each other in a cycle. Remove one of the links between them.')
  }

  const required = new Set(nodes.filter((node) => node.requiredGoal).map((node) => node.key))
  const terminal = keys.filter((key) => successors.get(key)!.size === 0)
  const toVisit = terminal.filter((key) => required.has(key))
  if (toVisit.length === 0) {
    add('NO_TERMINAL_GOAL', terminal, 'Mark at least one final node, with nothing after it, as a required goal.')
  } else {
    const leading = new Set(toVisit)
    // The set grows while it is read, which visits each added node once.
    for (const key of leading) {
      for (const before of predecessors.get(key)!) leading.add(before)
    }
    const stranded = keys.filter((key) => !leading.has(key))
    if (stranded.length > 0) {
      add(
        'NO_PATH_TO_GOAL',
        stranded,
        'These nodes do not lead to a required final goal. Link each one to a goal or remove it.',
      )
    }
  }

  const links = new Map<string, { edge: GateEdge; count: number }>()
  for (const edge of edges) {
    const id = JSON.stringify([edge.from, edge.to])
    const link = links.get(id)
    if (link) link.count++
    else links.set(id, { edge, count: 1 })
  }
  for (const { edge, count } of links.values()) {
    const ends = [edge.from, edge.to]
    if (!successors.has(edge.from) || !successors.has(edge.to)) {
      add('MISSING_ENDPOINT', ends, 'A link points to a node that does not exist.')
    }
    if (count > 1) add('DUPLICATE_EDGE', ends, 'This link appears more than once.')
    if (edge.from === edge.to) add('SELF_EDGE', [edge.from], 'A node cannot be its own prerequisite.')
  }

  const seen = new Set<string>()
  const twice = new Set<string>()
  for (const { key } of nodes) {
    if (seen.has(key)) twice.add(key)
    else seen.add(key)
  }
  const repeated = [...twice].sort(compare)
  if (repeated.length > 0) add('DUPLICATE_NODE_KEY', repeated, 'More than one node uses the same key.')

  const unsupported = [
    ...new Set(nodes.filter((node) => (node.prerequisiteMode ?? 'ALL') !== 'ALL').map((node) => node.key)),
  ].sort(compare)
  if (unsupported.length > 0) {
    add(
      'UNSUPPORTED_PREREQUISITE_MODE',
      unsupported,
      'Every prerequisite is required. Alternative prerequisites are not supported.',
    )
  }

  if (nodes.length > limits.maxNodes) {
    add('TOO_MANY_NODES', [], `A roadmap can have at most ${limits.maxNodes} nodes.`)
  }
  if (edges.length > limits.maxEdges) {
    add('TOO_MANY_EDGES', [], `A roadmap can have at most ${limits.maxEdges} links.`)
  }

  return failures.sort(
    (a, b) => CODES.indexOf(a.code) - CODES.indexOf(b.code) || compareKeys(a.nodeKeys, b.nodeKeys),
  )
}
