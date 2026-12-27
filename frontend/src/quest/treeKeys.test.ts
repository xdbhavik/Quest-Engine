import { expect, test } from 'vitest'
import { moveFrom, readingOrder } from './treeKeys'

// Two columns of two, and one node after them.
const places = new Map([
  ['end', { x: 600, y: 0 }],
  ['b2', { x: 300, y: 100 }],
  ['a2', { x: 0, y: 100 }],
  ['b1', { x: 300, y: 0 }],
  ['a1', { x: 0, y: 0 }],
])
const edges = [
  { from: 'a1', to: 'b1' },
  { from: 'a1', to: 'b2' },
  { from: 'a2', to: 'b2' },
  { from: 'b1', to: 'end' },
]

test('reads column by column, each from the top', () => {
  expect(readingOrder(places)).toEqual(['a1', 'a2', 'b1', 'b2', 'end'])
})

test.each([
  ['ArrowRight', 'a1', 'b1'],
  ['ArrowRight', 'a2', 'b2'],
  ['ArrowLeft', 'b2', 'a2'],
  ['ArrowLeft', 'end', 'b1'],
  ['ArrowDown', 'b1', 'b2'],
  ['ArrowUp', 'a2', 'a1'],
  ['Home', 'b2', 'a1'],
  ['End', 'a1', 'end'],
  ['ArrowRight', 'end', null],
  ['ArrowRight', 'b2', null],
  ['ArrowLeft', 'a1', null],
  ['ArrowUp', 'a1', null],
  ['ArrowDown', 'b2', null],
  ['x', 'a1', null],
  ['ArrowDown', 'gone', null],
])('%s from %s goes to %s', (key, from, to) => {
  expect(moveFrom(from, key, places, edges)).toBe(to)
})
