import { useEffect, useState, type KeyboardEvent } from 'react'
import type { EnrollmentDetail, NodeState, QuestNode } from '../api'
import type { Point } from '../editor/layout'
import { linkKey, type Size } from '../editor/nodeSize'
import { needs, stateNames } from './progress'
import { moveFrom, readingOrder, TREE_KEYS } from './treeKeys'
import { useLayout } from './useLayout'

const SIZE: Size = { width: 220, height: 88 }
const MARGIN = 6
const SHOWN = 26

/** The state is told by the icon, the word and the border, never by colour alone (§4.3). */
const stateIcons: Record<NodeState, string> = {
  LOCKED: '⊘',
  AVAILABLE: '○',
  IN_PROGRESS: '◐',
  COMPLETED: '✓',
  CREDITED: '★',
}

export const treeNodeId = (key: string) => `tree-step-${key}`

interface Props {
  detail: EnrollmentDetail
  selected: string | null
  onSelect: (key: string) => void
  /** Told when the graph cannot be drawn. */
  onFail: () => void
}

/** The graph of a quest, drawn as SVG (§4.3, §12). */
export function SkillTree({ detail, selected, onSelect, onFail }: Props) {
  const { layout, failed } = useLayout(detail.nodes, detail.edges, SIZE)

  /** The node that last had the focus. The tree is one tab stop, and tabbing into it lands there. */
  const [focused, setFocused] = useState<string | null>(null)

  useEffect(() => {
    if (failed) onFail()
  }, [failed])

  if (!layout) return failed ? null : <p>Drawing the skill tree…</p>

  const { places, routes, width, height } = layout
  const nodes = new Map(detail.nodes.map((node) => [node.key, node]))
  // The critical path is a chain, so its links are those between neighbours.
  const critical = new Set(detail.criticalPath)
  const chain = new Set(detail.criticalPath.slice(1).map((to, i) => linkKey(detail.criticalPath[i]!, to)))

  const tabStop = focused && places.has(focused) ? focused : readingOrder(places)[0]

  function press(event: KeyboardEvent, key: string) {
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault()
      onSelect(key)
    } else if (TREE_KEYS.includes(event.key) && !event.altKey && !event.ctrlKey && !event.metaKey) {
      // Also when there is nowhere to go, so that the page does not scroll instead.
      event.preventDefault()
      const to = moveFrom(key, event.key, places, detail.edges)
      if (to) document.getElementById(treeNodeId(to))?.focus()
    }
  }

  function path(from: Point, to: Point, key: string) {
    const points = routes.get(key) ?? [
      { x: from.x + SIZE.width, y: from.y + SIZE.height / 2 },
      { x: to.x, y: to.y + SIZE.height / 2 },
    ]
    return `M ${points.map((point) => `${point.x} ${point.y}`).join(' L ')}`
  }

  return (
    <div className="tree">
      <p className="mark">Thick lines and the words “Critical path” mark the longest chain of work left.</p>
      <div className="canvas">
        <svg
          role="group"
          aria-label={`Skill tree of ${detail.nodes.length} steps. Left and right follow links, up and down move within a column, Enter opens a step.`}
          width={width + 2 * MARGIN}
          height={height + 2 * MARGIN}
          viewBox={`${-MARGIN} ${-MARGIN} ${width + 2 * MARGIN} ${height + 2 * MARGIN}`}
        >
          <defs>
            <marker
              id="tree-arrow"
              viewBox="0 0 10 10"
              refX="10"
              refY="5"
              markerWidth="10"
              markerHeight="10"
              markerUnits="userSpaceOnUse"
              orient="auto"
            >
              <path d="M0 0L10 5L0 10z" />
            </marker>
          </defs>
          {detail.edges.map((edge) => {
            const from = places.get(edge.from)
            const to = places.get(edge.to)
            if (!from || !to) return null
            const key = linkKey(edge.from, edge.to)
            const classes = ['edge', chain.has(key) && 'critical', nodes.get(edge.to)?.state === 'LOCKED' && 'dim']
            return (
              <path
                key={key}
                data-link={key}
                className={classes.filter(Boolean).join(' ')}
                d={path(from, to, key)}
                markerEnd="url(#tree-arrow)"
              />
            )
          })}
          {detail.nodes.map((node) => {
            const at = places.get(node.key)
            if (!at) return null
            return (
              <TreeNode
                key={node.key}
                node={node}
                at={at}
                critical={critical.has(node.key)}
                selected={node.key === selected}
                tabStop={node.key === tabStop}
                label={labelOf(node, critical.has(node.key), needs(detail, node.key))}
                onSelect={onSelect}
                onFocus={setFocused}
                onKey={press}
              />
            )
          })}
        </svg>
      </div>
    </div>
  )
}

/** Everything the picture says of a step, and what it needs, in words. */
function labelOf(node: QuestNode, critical: boolean, before: QuestNode[]): string {
  return [
    node.title,
    stateNames[node.state],
    `${node.estimatedMinutes} minutes`,
    node.requiredGoal && 'required goal',
    critical && 'on the critical path',
    node.prerequisiteReopened && 'a step it needs was reopened',
    before.length > 0 && `needs ${before.map((each) => each.title).join(', ')}`,
  ]
    .filter(Boolean)
    .join(', ')
}

interface NodeProps {
  node: QuestNode
  at: Point
  critical: boolean
  selected: boolean
  tabStop: boolean
  label: string
  onSelect: (key: string) => void
  onFocus: (key: string) => void
  onKey: (event: KeyboardEvent, key: string) => void
}

function TreeNode({ node, at, critical, selected, tabStop, label, onSelect, onFocus, onKey }: NodeProps) {
  const marks = [node.requiredGoal && 'Required goal', critical && 'Critical path'].filter(Boolean).join(' · ')
  return (
    <g
      id={treeNodeId(node.key)}
      data-key={node.key}
      className={`tree-node ${node.state.toLowerCase()}${selected ? ' chosen' : ''}`}
      transform={`translate(${at.x} ${at.y})`}
      role="button"
      tabIndex={tabStop ? 0 : -1}
      aria-label={label}
      aria-expanded={selected}
      onClick={() => onSelect(node.key)}
      onFocus={() => onFocus(node.key)}
      onKeyDown={(event) => onKey(event, node.key)}
    >
      <title>{node.title}</title>
      {/* Drawn round the box while the node has the keyboard's focus, so that the state's border stays. */}
      <rect className="ring" x="-4" y="-4" width={SIZE.width + 8} height={SIZE.height + 8} rx="9" />
      <rect className="box" width={SIZE.width} height={SIZE.height} rx="6" />
      {/* SVG has no double border, so a finished step gets a second line inside. */}
      {node.state === 'COMPLETED' && (
        <rect className="inner" x="5" y="5" width={SIZE.width - 10} height={SIZE.height - 10} rx="3" />
      )}
      <text x="12" y="22">
        {node.title.length > SHOWN ? `${node.title.slice(0, SHOWN - 1)}…` : node.title}
      </text>
      <text x="12" y="42" className="mark">
        {stateIcons[node.state]} {stateNames[node.state]}
      </text>
      {marks && (
        <text x="12" y="60" className="mark">
          {marks}
        </text>
      )}
      {node.prerequisiteReopened && (
        <text x="12" y="77" className="mark">
          ↺ Needed step reopened
        </text>
      )}
    </g>
  )
}
