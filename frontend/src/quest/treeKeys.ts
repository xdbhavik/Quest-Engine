/** Where the keyboard goes from a node of the skill tree (§4.3, task 1.11.8). */

import type { Point } from '../editor/layout'

export const TREE_KEYS = ['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown', 'Home', 'End']

/** Column by column from the left, each from the top. */
export function readingOrder(places: Map<string, Point>): string[] {
  return [...places.keys()].sort((a, b) => places.get(a)!.x - places.get(b)!.x || places.get(a)!.y - places.get(b)!.y)
}

/**
 * The node a key leads to, or null if there is none that way. Left and right follow links, taking the node nearest in
 * height; up and down move within a column.
 */
export function moveFrom(
  from: string,
  key: string,
  places: Map<string, Point>,
  edges: { from: string; to: string }[],
): string | null {
  const here = places.get(from)
  if (!here) return null
  const order = readingOrder(places)
  if (key === 'Home') return order[0]!
  if (key === 'End') return order.at(-1)!
  if (key === 'ArrowLeft' || key === 'ArrowRight') {
    const linked =
      key === 'ArrowRight'
        ? edges.filter((edge) => edge.from === from).map((edge) => edge.to)
        : edges.filter((edge) => edge.to === from).map((edge) => edge.from)
    const height = (node: string) => Math.abs(places.get(node)!.y - here.y)
    return order.filter((node) => linked.includes(node)).sort((a, b) => height(a) - height(b))[0] ?? null
  }
  if (key === 'ArrowUp' || key === 'ArrowDown') {
    const column = order.filter((node) => Math.abs(places.get(node)!.x - here.x) < 1)
    return column[column.indexOf(from) + (key === 'ArrowDown' ? 1 : -1)] ?? null
  }
  return null
}
