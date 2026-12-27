import { useEffect } from 'react'
import type { EnrollmentDetail, NodeState, QuestNode } from '../api'
import type { Point } from '../editor/layout'
import { linkKey, type Size } from '../editor/nodeSize'
import { stateNames } from './progress'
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

  useEffect(() => {
    if (failed) onFail()
  }, [failed])

  if (!layout) return failed ? null : <p>Drawing the skill tree…</p>

  const { places, routes, width, height } = layout
  const nodes = new Map(detail.nodes.map((node) => [node.key, node]))
  // The critical path is a chain, so its links are those between neighbours.
  const critical = new Set(detail.criticalPath)
  const chain = new Set(detail.criticalPath.slice(1).map((to, i) => linkKey(detail.criticalPath[i]!, to)))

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
                onSelect={onSelect}
              />
            )
          })}
        </svg>
      </div>
    </div>
  )
}

interface NodeProps {
  node: QuestNode
  at: Point
  critical: boolean
  selected: boolean
  onSelect: (key: string) => void
}

function TreeNode({ node, at, critical, selected, onSelect }: NodeProps) {
  const marks = [node.requiredGoal && 'Required goal', critical && 'Critical path'].filter(Boolean).join(' · ')
  return (
    <g
      id={treeNodeId(node.key)}
      data-key={node.key}
      className={`tree-node ${node.state.toLowerCase()}${selected ? ' chosen' : ''}`}
      transform={`translate(${at.x} ${at.y})`}
      onClick={() => onSelect(node.key)}
    >
      <title>{node.title}</title>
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
