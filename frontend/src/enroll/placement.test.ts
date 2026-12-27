import { expect, test } from 'vitest'
import type { PlacementQuestion } from '../api'
import { nodeView } from '../editor/testData'
import { askable, counted } from './placement'

const version = {
  id: 'v1',
  versionNo: 1,
  nodes: [nodeView('a', 'A'), nodeView('b', 'B'), nodeView('c', 'C'), nodeView('g', 'G', { requiredGoal: true })],
  edges: [
    { from: 'a', to: 'b' },
    { from: 'c', to: 'g' },
  ],
}

const q = (nodeKey: string, from: PlacementQuestion['from']): PlacementQuestion => ({ nodeKey, from, question: nodeKey })

const keys = (list: PlacementQuestion[]) => list.map((each) => each.nodeKey)

test('asks what the level reaches, prerequisites first, and never about a goal', () => {
  const questions = [q('b', 'BEGINNER'), q('a', 'BEGINNER'), q('c', 'ADVANCED'), q('g', 'BEGINNER')]

  expect(keys(askable(version, questions, 'INTERMEDIATE'))).toEqual(['a', 'b'])
  expect(keys(askable(version, questions, 'ADVANCED'))).toEqual(['a', 'c', 'b'])
})

test('asks nothing that could not be credited because a prerequisite has no question', () => {
  expect(askable(version, [q('b', 'BEGINNER')], 'ADVANCED')).toEqual([])
})

test('counts a confirmation only while its prerequisites count', () => {
  const asked = askable(version, [q('a', 'BEGINNER'), q('b', 'BEGINNER')], 'BEGINNER')

  expect([...counted(asked, new Set(['a', 'b']), version.edges)]).toEqual(['a', 'b'])
  expect([...counted(asked, new Set(['b']), version.edges)]).toEqual([])
  expect([...counted([], new Set(['a']), version.edges)]).toEqual([])
})
