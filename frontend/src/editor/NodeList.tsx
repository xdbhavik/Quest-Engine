import { titleOf, type Draft, type DraftNode } from './draft'

export function prerequisitesOf(draft: Draft, node: DraftNode): DraftNode[] {
  const before = new Set(draft.edges.filter((edge) => edge.to === node.key).map((edge) => edge.from))
  return draft.nodes.filter((other) => before.has(other.key))
}

/** The graph in words, for reading. */
export function NodeList({ draft }: { draft: Draft }) {
  return (
    <ul aria-label="Nodes">
      {draft.nodes.map((node) => {
        const before = prerequisitesOf(draft, node)
        return (
          <li key={node.key}>
            <h3>{titleOf(node)}</h3>
            <p>
              {node.estimatedMinutes} minutes, tier {node.tier}
              {node.requiredGoal && ', required goal'}
            </p>
            {node.description && <p className="description">{node.description}</p>}
            {before.length > 0 && <p>Needs: {before.map(titleOf).join(', ')}</p>}
          </li>
        )
      })}
    </ul>
  )
}
