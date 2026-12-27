import { useEffect, useRef } from 'react'
import type { EnrollmentDetail, QuestNode } from '../api'
import { isWebAddress } from '../editor/webAddress'
import { live, needs, stateNames } from './progress'

export type NodeAction = 'start' | 'complete' | 'abandon' | 'reopen'

interface Props {
  detail: EnrollmentDetail
  node: QuestNode
  /** A change is on its way. Controls stay focusable, and the page ignores them until it is answered. */
  busy: boolean
  error: string
  onAction: (action: NodeAction) => void
  onTick: (itemKey: string, done: boolean) => void
  onClose: () => void
}

/** The side drawer: one step's checklist, estimate, resources and actions. */
export function NodeDrawer({ detail, node, busy, error, onAction, onTick, onClose }: Props) {
  const heading = useRef<HTMLHeadingElement>(null)
  const before = needs(detail, node.key)
  const working = live(detail)
  const tickable = working && node.state !== 'LOCKED' && node.state !== 'CREDITED'

  useEffect(() => heading.current?.focus(), [node.key])

  // A button that was used may be gone, such as Start once started. The focus is not left nowhere.
  useEffect(() => {
    if (!busy && document.activeElement === document.body) heading.current?.focus()
  }, [busy, node.state])

  const button = (action: NodeAction, name: string) => (
    <button type="button" aria-disabled={busy} onClick={() => onAction(action)}>
      {name}
    </button>
  )

  return (
    <aside className="drawer" aria-labelledby="drawer-heading">
      <h3 id="drawer-heading" ref={heading} tabIndex={-1}>
        {node.title}
      </h3>
      <button type="button" onClick={onClose}>
        Close
      </button>
      <p>
        <strong>{stateNames[node.state]}</strong>. {node.estimatedMinutes} minutes, {node.xpValue} XP, tier {node.tier}
        {node.requiredGoal && ', required goal'}
      </p>
      {node.prerequisiteReopened && <p>A step this one needs was reopened.</p>}
      {node.description && <p className="description">{node.description}</p>}
      {before.length > 0 && (
        <p>Needs: {before.map((each) => `${each.title} (${stateNames[each.state].toLowerCase()})`).join(', ')}</p>
      )}
      {error && <p role="alert">{error}</p>}
      {working && (
        <p>
          {node.state === 'AVAILABLE' && button('start', 'Start')}
          {node.state === 'IN_PROGRESS' && button('complete', 'Complete')}
          {node.state === 'IN_PROGRESS' && button('abandon', 'Stop working on it')}
          {node.state === 'COMPLETED' && button('reopen', 'Reopen')}
        </p>
      )}
      {node.checklist.length > 0 && (
        <fieldset>
          <legend>Checklist</legend>
          {node.checklist.map((item) => (
            <label key={item.key}>
              <input
                type="checkbox"
                checked={item.done}
                disabled={!tickable}
                aria-disabled={busy}
                onChange={(e) => onTick(item.key, e.target.checked)}
              />{' '}
              {item.label} ({item.estimatedMinutes} minutes)
            </label>
          ))}
        </fieldset>
      )}
      <h4>Resources</h4>
      {node.resourceFit === 'NONE_LISTED' && <p>No resources are listed for this step.</p>}
      {node.resourceFit === 'NONE_FIT' && <p>None of its resources meets your cost and language limits.</p>}
      {node.resources.length > 0 && (
        <ul>
          {node.resources.map((resource, index) => (
            <li key={index}>
              {isWebAddress(resource.url) ? (
                <a href={resource.url} target="_blank" rel="noopener noreferrer">
                  {resource.title || resource.url}
                </a>
              ) : (
                `${resource.title} ${resource.url}`
              )}{' '}
              ({resource.kind.toLowerCase()}, {resource.cost.toLowerCase()}, {resource.language})
            </li>
          ))}
        </ul>
      )}
    </aside>
  )
}
