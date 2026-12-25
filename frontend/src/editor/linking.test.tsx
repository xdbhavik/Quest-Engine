import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { fromVersion } from './draft'
import { GraphCanvas } from './GraphCanvas'
import { nodeView } from './testData'

afterEach(cleanup)

const draft = fromVersion({
  id: 'v1',
  versionNo: 1,
  nodes: [nodeView('n1', 'Basics'), nodeView('n2', 'A game'), nodeView('n3', 'A tool')],
  edges: [{ from: 'n1', to: 'n2' }],
})

function show(edit = true) {
  const onLink = vi.fn()
  const onUnlink = vi.fn()
  const view = render(
    <GraphCanvas draft={draft} onLink={edit ? onLink : undefined} onUnlink={edit ? onUnlink : undefined} />,
  )
  const find = (selector: string) => view.container.querySelector(selector)!
  return { onLink, onUnlink, find, view }
}

test('dragging from a handle onto another node links them', () => {
  const { onLink, find } = show()
  fireEvent.pointerDown(find('[data-handle="n1"]'), { button: 0 })
  fireEvent.pointerUp(find('g[data-key="n3"] rect'))

  expect(onLink).toHaveBeenCalledExactlyOnceWith('n1', 'n3')
})

test.each([
  ['on the node it started from', 'g[data-key="n1"] rect'],
  ['on empty space', 'svg'],
])('letting go %s links nothing, and ends the drag', (_name, where) => {
  const { onLink, find, view } = show()
  fireEvent.pointerDown(find('[data-handle="n1"]'), { button: 0 })
  expect(view.container.querySelector('.drawing')).not.toBeNull()
  fireEvent.pointerUp(find(where))
  fireEvent.pointerUp(find('g[data-key="n3"] rect'))

  expect(onLink).not.toHaveBeenCalled()
  expect(view.container.querySelector('.drawing')).toBeNull()
})

test('only the main button draws', () => {
  const { onLink, find } = show()
  fireEvent.pointerDown(find('[data-handle="n1"]'), { button: 2 })
  fireEvent.pointerUp(find('g[data-key="n3"] rect'))

  expect(onLink).not.toHaveBeenCalled()
})

test('a selected link is named and can be removed', () => {
  const { onUnlink, find } = show()
  fireEvent.click(find('.hit'))
  expect(screen.getByText(/Selected: A game needs Basics\./)).toBeTruthy()
  fireEvent.click(screen.getByRole('button', { name: 'Remove link' }))

  expect(onUnlink).toHaveBeenCalledExactlyOnceWith('n1', 'n2')
  expect(screen.queryByRole('button', { name: 'Remove link' })).toBeNull()
})

test('outside edit mode there is nothing to drag or select', () => {
  const { view } = show(false)

  expect(view.container.querySelector('.handle, .hit')).toBeNull()
})
