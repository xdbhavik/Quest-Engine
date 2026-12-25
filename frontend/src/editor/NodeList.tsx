import { titleOf, type Draft, type DraftNode } from './draft'

export function prerequisitesOf(draft: Draft, node: DraftNode): DraftNode[] {
  const before = new Set(draft.edges.filter((edge) => edge.to === node.key).map((edge) => edge.from))
  return draft.nodes.filter((other) => before.has(other.key))
}

interface Props {
  draft: Draft
  /** Given in edit mode, where each node can be chosen. */
  onSelect?: (key: string) => void
  selected?: string | null
}

/** The graph in words. */
export function NodeList({ draft, onSelect, selected }: Props) {
  return (
    <ul aria-label="Nodes">
      {draft.nodes.map((node) => {
        const before = prerequisitesOf(draft, node)
        return (
          <li key={node.key}>
            <h3>
              {onSelect ? (
                <button type="button" aria-pressed={node.key === selected} onClick={() => onSelect(node.key)}>
                  {titleOf(node)}
                </button>
              ) : (
                titleOf(node)
              )}
            </h3>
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
