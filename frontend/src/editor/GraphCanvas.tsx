import { useEffect, useState, type PointerEvent } from 'react'
import { titleOf, type Draft, type DraftEdge } from './draft'
import { useLayout } from '../quest/useLayout'
import { NODE_HEIGHT, NODE_SIZE, NODE_WIDTH } from './nodeSize'
import type { Problem } from './problems'

const MARGIN = 4
const SHOWN = 22

interface Props {
  draft: Draft
  /** Nodes these name are marked. */
  refused?: Problem[]
  /** Given in edit mode: dragging from a node's handle onto another node links them. */
  onLink?: (from: string, to: string) => void
  /** Given in edit mode: a link can be selected and removed. */
  onUnlink?: (from: string, to: string) => void
}

/** The picture of the graph. The list under it says the same in words, and is the keyboard's way in. */
export function GraphCanvas({ draft, onLink, onUnlink, refused = [] }: Props) {
  /** The link being drawn: where it starts and where the pointer is. */
  const [drag, setDrag] = useState<{ from: string; x: number; y: number } | null>(null)
  const [chosen, setChosen] = useState<DraftEdge | null>(null)
  const { layout, failed } = useLayout(draft.nodes, draft.edges, NODE_SIZE)
  const dragging = drag !== null

  // Letting go anywhere ends the drag. A node sees the release first, because its handler runs before this one.
  useEffect(() => {
    if (!dragging) return
    const end = () => setDrag(null)
    window.addEventListener('pointerup', end)
    window.addEventListener('pointercancel', end)
    return () => {
      window.removeEventListener('pointerup', end)
      window.removeEventListener('pointercancel', end)
    }
  }, [dragging])

  if (draft.nodes.length === 0) return <p>This roadmap has no nodes yet.</p>
  if (failed) return <p role="alert">The diagram could not be drawn. The list below says the same.</p>
  if (!layout) return <p>Drawing the diagram…</p>
  // While a changed graph is being placed, the last picture stays, without the nodes it does not know yet.
  const { places, width, height } = layout

  function pointAt(event: PointerEvent) {
    const box = event.currentTarget.closest('svg')!.getBoundingClientRect()
    return { x: event.clientX - box.left - MARGIN, y: event.clientY - box.top - MARGIN }
  }

  function start(event: PointerEvent, from: string) {
    if (event.button !== 0) return
    event.preventDefault()
    // A touch is captured by where it began, which would keep the release from the node under it.
    const target = event.currentTarget
    if (target.hasPointerCapture?.(event.pointerId)) target.releasePointerCapture(event.pointerId)
    setDrag({ from, ...pointAt(event) })
  }

  const titles = new Map(draft.nodes.map((node) => [node.key, titleOf(node)]))
  // A link removed some other way is no longer selected.
  const selected = onUnlink && draft.edges.find((edge) => edge.from === chosen?.from && edge.to === chosen.to)
  const origin = drag && places.get(drag.from)

  return (
    <>
      <div className={onLink ? 'canvas linking' : 'canvas'}>
        <svg
          role="img"
          aria-label={`Diagram of ${draft.nodes.length} nodes and ${draft.edges.length} prerequisite links, listed below`}
          width={width + 2 * MARGIN}
          height={height + 2 * MARGIN}
          viewBox={`${-MARGIN} ${-MARGIN} ${width + 2 * MARGIN} ${height + 2 * MARGIN}`}
          onPointerMove={(event) => {
            if (!drag) return
            const at = pointAt(event)
            setDrag({ from: drag.from, ...at })
          }}
        >
          <defs>
            <marker id="arrow" viewBox="0 0 10 10" refX="10" refY="5" markerWidth="8" markerHeight="8" orient="auto">
              <path d="M0 0L10 5L0 10z" />
            </marker>
          </defs>
          {draft.edges.map((edge) => {
            const from = places.get(edge.from)
            const to = places.get(edge.to)
            if (!from || !to) return null
            const ends = {
              x1: from.x + NODE_WIDTH,
              y1: from.y + NODE_HEIGHT / 2,
              x2: to.x,
              y2: to.y + NODE_HEIGHT / 2,
            }
            return (
              <g key={`${edge.from} ${edge.to}`} data-link={`${edge.from} ${edge.to}`}>
                <line className={edge === selected ? 'edge selected' : 'edge'} {...ends} markerEnd="url(#arrow)" />
                {/* A wider line that cannot be seen, so that a thin one can be hit. */}
                {onUnlink && <line className="hit" {...ends} onClick={() => setChosen(edge)} />}
              </g>
            )
          })}
          {draft.nodes.map((node) => {
            const flagged = refused.some((problem) => problem.nodeKeys.includes(node.key))
            const place = places.get(node.key)
            if (!place) return null
            const { x, y } = place
            const title = titleOf(node)
            return (
              <g
                key={node.key}
                transform={`translate(${x} ${y})`}
                data-key={node.key}
                onPointerUp={() => {
                  if (drag && drag.from !== node.key) onLink?.(drag.from, node.key)
                }}
              >
                <title>{title}</title>
                <rect
                  className={['node', node.requiredGoal && 'goal', flagged && 'flagged'].filter(Boolean).join(' ')}
                  width={NODE_WIDTH}
                  height={NODE_HEIGHT}
                  rx="6"
                />
                <text x="10" y="22">
                  {title.length > SHOWN ? `${title.slice(0, SHOWN - 1)}…` : title}
                </text>
                {node.requiredGoal && (
                  <text x="10" y="44" className="mark">
                    Required goal
                  </text>
                )}
                {flagged && (
                  <text x="105" y="44" className="mark">
                    ⚠ Problem
                  </text>
                )}
                {onLink && (
                  <circle
                    className="handle"
                    data-handle={node.key}
                    cx={NODE_WIDTH - 10}
                    cy={NODE_HEIGHT / 2}
                    r="8"
                    onPointerDown={(event) => start(event, node.key)}
                  />
                )}
              </g>
            )
          })}
          {drag && origin && (
            <line
              className="drawing"
              x1={origin.x + NODE_WIDTH}
              y1={origin.y + NODE_HEIGHT / 2}
              x2={drag.x}
              y2={drag.y}
            />
          )}
        </svg>
      </div>
      {onLink && <p>Drag the dot on a node onto the node that needs it. Select a line to remove it.</p>}
      {selected && (
        <p>
          Selected: {titles.get(selected.to)} needs {titles.get(selected.from)}.{' '}
          <button
            type="button"
            onClick={() => {
              onUnlink!(selected.from, selected.to)
              setChosen(null)
            }}
          >
            Remove link
          </button>
        </p>
      )}
    </>
  )
}
