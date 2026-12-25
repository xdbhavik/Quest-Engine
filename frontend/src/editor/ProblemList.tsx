import type { Draft } from './draft'
import { namesOf, type Problem } from './problems'

export function ProblemList({ draft, problems }: { draft: Draft; problems: Problem[] }) {
  return (
    <section aria-labelledby="problems-heading" aria-live="polite">
      <h3 id="problems-heading">Problems: {problems.length}</h3>
      <ul>
        {problems.map((problem, index) => {
          const names = namesOf(draft, problem.nodeKeys)
          return (
            <li key={index}>
              {problem.message}
              {names && ` Nodes: ${names}.`}
            </li>
          )
        })}
      </ul>
    </section>
  )
}
