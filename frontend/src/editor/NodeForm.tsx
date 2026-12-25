import { useEffect, useRef, useState, type Dispatch } from 'react'
import { ChecklistFields } from './ChecklistFields'
import { titleOf, type Change, type Draft, type DraftNode } from './draft'
import { prerequisitesOf } from './NodeList'
import { NumberField } from './NumberField'
import { WarningIcon } from './ProblemList'
import type { Problem } from './problems'
import { ResourceFields } from './ResourceFields'

interface Props {
  draft: Draft
  node: DraftNode
  dispatch: Dispatch<Change>
  onDelete: () => void
  refused?: Problem[]
}

/** Every change to one node, without a pointer. */
export function NodeForm({ draft, node, dispatch, onDelete, refused = [] }: Props) {
  const [choice, setChoice] = useState('')
  const title = useRef<HTMLInputElement>(null)
  const before = prerequisitesOf(draft, node)
  const candidates = draft.nodes.filter((other) => other.key !== node.key && !before.includes(other))
  const change = (patch: Partial<DraftNode>) => dispatch({ type: 'change', key: node.key, patch })

  useEffect(() => title.current?.focus(), [])

  return (
    <section aria-labelledby="node-form-heading">
      <h3 id="node-form-heading">Node: {titleOf(node)}</h3>
      {refused
        .filter((problem) => problem.nodeKeys.includes(node.key))
        .map((problem, index) => (
          <p key={index} className="refused">
            <WarningIcon />
            Problem: {problem.message}
          </p>
        ))}
      <label>
        Node title
        <input ref={title} maxLength={120} value={node.title} onChange={(e) => change({ title: e.target.value })} />
      </label>
      <label>
        Description
        <textarea maxLength={2000} value={node.description} onChange={(e) => change({ description: e.target.value })} />
      </label>
      <NumberField label="Tier (1 to 20)" min={1} max={20} value={node.tier} onChange={(tier) => change({ tier })} />
      <NumberField
        label="Estimated minutes"
        min={1}
        max={10000}
        value={node.estimatedMinutes}
        onChange={(estimatedMinutes) => change({ estimatedMinutes })}
      />
      <label>
        <input
          type="checkbox"
          checked={node.requiredGoal}
          onChange={(e) => change({ requiredGoal: e.target.checked })}
        />{' '}
        Required goal
      </label>

      <fieldset>
        <legend>Prerequisites</legend>
        {before.length === 0 && <p>None.</p>}
        <ul>
          {before.map((other) => (
            <li key={other.key}>
              {titleOf(other)}{' '}
              <button
                type="button"
                aria-label={`Remove prerequisite ${titleOf(other)}`}
                onClick={() => dispatch({ type: 'removeEdge', from: other.key, to: node.key })}
              >
                Remove
              </button>
            </li>
          ))}
        </ul>
        <label>
          Add a prerequisite
          <select value={choice} onChange={(e) => setChoice(e.target.value)}>
            <option value="">Choose a node</option>
            {candidates.map((other) => (
              <option key={other.key} value={other.key}>
                {titleOf(other)}
              </option>
            ))}
          </select>
        </label>
        <button
          type="button"
          disabled={!candidates.some((other) => other.key === choice)}
          onClick={() => {
            dispatch({ type: 'addEdge', from: choice, to: node.key })
            setChoice('')
          }}
        >
          Add prerequisite
        </button>
      </fieldset>

      <ChecklistFields items={node.checklist} onChange={(checklist) => change({ checklist })} />
      <ResourceFields items={node.resources} onChange={(resources) => change({ resources })} />

      <button type="button" onClick={onDelete}>
        Delete node
      </button>
    </section>
  )
}
