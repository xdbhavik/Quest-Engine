import { titleOf, type Draft } from './draft'
import { layout, NODE_HEIGHT, NODE_WIDTH } from './layout'

const MARGIN = 4
const SHOWN = 22

/** The picture of the graph. The list under it says the same in words, and is the keyboard's way in. */
export function GraphCanvas({ draft }: { draft: Draft }) {
  const { places, width, height } = layout(draft)
  if (draft.nodes.length === 0) return <p>This roadmap has no nodes yet.</p>

  return (
    <div className="canvas">
      <svg
        role="img"
        aria-label={`Diagram of ${draft.nodes.length} nodes and ${draft.edges.length} prerequisite links, listed below`}
        width={width + 2 * MARGIN}
        height={height + 2 * MARGIN}
        viewBox={`${-MARGIN} ${-MARGIN} ${width + 2 * MARGIN} ${height + 2 * MARGIN}`}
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
          return (
            <line
              key={`${edge.from} ${edge.to}`}
              className="edge"
              x1={from.x + NODE_WIDTH}
              y1={from.y + NODE_HEIGHT / 2}
              x2={to.x}
              y2={to.y + NODE_HEIGHT / 2}
              markerEnd="url(#arrow)"
            />
          )
        })}
        {draft.nodes.map((node) => {
          const { x, y } = places.get(node.key)!
          const title = titleOf(node)
          return (
            <g key={node.key} transform={`translate(${x} ${y})`} data-key={node.key}>
              <title>{title}</title>
              <rect className={node.requiredGoal ? 'node goal' : 'node'} width={NODE_WIDTH} height={NODE_HEIGHT} rx="6" />
              <text x="10" y="22">
                {title.length > SHOWN ? `${title.slice(0, SHOWN - 1)}…` : title}
              </text>
              {node.requiredGoal && (
                <text x="10" y="44" className="mark">
                  Required goal
                </text>
              )}
            </g>
          )
        })}
      </svg>
    </div>
  )
}
