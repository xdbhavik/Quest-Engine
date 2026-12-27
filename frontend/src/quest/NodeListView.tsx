import type { EnrollmentDetail } from '../api'
import { inOrder, needs, stateNames } from './progress'

interface Props {
  detail: EnrollmentDetail
  selected: string | null
  onSelect: (key: string) => void
}

export const listButtonId = (key: string) => `step-${key}`

/** List mode: every step, each after those it needs. */
export function NodeListView({ detail, selected, onSelect }: Props) {
  const critical = new Set(detail.criticalPath)
  return (
    <ol aria-label="Steps" className="steps">
      {inOrder(detail.nodes, detail.edges).map((node) => {
        const before = needs(detail, node.key)
        return (
          <li key={node.key} className={`step ${node.state.toLowerCase()}`}>
            <button
              type="button"
              id={listButtonId(node.key)}
              aria-expanded={node.key === selected}
              onClick={() => onSelect(node.key)}
            >
              {node.title}
            </button>{' '}
            <strong>{stateNames[node.state]}</strong>, {node.estimatedMinutes} minutes
            {node.requiredGoal && ', required goal'}
            {critical.has(node.key) && ', on the critical path'}
            {node.prerequisiteReopened && ', a step it needs was reopened'}
            {before.length > 0 && <p className="mark">Needs: {before.map((each) => each.title).join(', ')}</p>}
          </li>
        )
      })}
    </ol>
  )
}
