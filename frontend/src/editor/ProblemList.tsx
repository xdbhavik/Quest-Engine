import type { Draft } from './draft'
import { namesOf, type Problem } from './problems'

/** A mark beside a problem, so that it is not told by color alone. The words beside it say the same. */
export function WarningIcon() {
  return (
    <span aria-hidden="true" className="warning">
      ⚠{' '}
    </span>
  )
}

export function ProblemItems({ draft, problems }: { draft: Draft; problems: Problem[] }) {
  return (
    <ul>
      {problems.map((problem, index) => {
        const names = namesOf(draft, problem.nodeKeys)
        return (
          <li key={index}>
            <WarningIcon />
            {problem.message}
            {names && ` Nodes: ${names}.`}
          </li>
        )
      })}
    </ul>
  )
}

export function ProblemList({ draft, problems }: { draft: Draft; problems: Problem[] }) {
  return (
    <section aria-labelledby="problems-heading" aria-live="polite">
      <h3 id="problems-heading">Problems: {problems.length}</h3>
      <ProblemItems draft={draft} problems={problems} />
    </section>
  )
}
