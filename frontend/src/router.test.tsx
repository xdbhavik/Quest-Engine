import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, test } from 'vitest'
import { Link, match, navigate, usePath } from './router'

afterEach(() => {
  cleanup()
  window.history.replaceState(null, '', '/')
})

test.each([
  ['/', { name: 'home' }],
  ['/daily', { name: 'daily' }],
  ['/catalog', { name: 'catalog' }],
  ['/roadmaps', { name: 'roadmaps' }],
  ['/roadmaps/ab-12', { name: 'editor', id: 'ab-12' }],
  ['/roadmaps/ab-12/enroll', { name: 'enroll', id: 'ab-12' }],
  ['/enrollments/ab-12', { name: 'enrollment', id: 'ab-12' }],
  ['/roadmaps/nope', { name: 'missing' }],
  ['/roadmaps/ab-12/', { name: 'missing' }],
  ['/enrollments', { name: 'missing' }],
])('%s is matched', (path, route) => {
  expect(match(path)).toEqual(route)
})

function Where() {
  return (
    <>
      <p>At {usePath()}</p>
      <Link href="/catalog">Catalog</Link>
      <Link href="/roadmaps/aaaa">Editor</Link>
    </>
  )
}

/** Whether the link kept the browser from loading a page. */
function followed(name: string, click: MouseEventInit = {}) {
  return !fireEvent.click(screen.getByRole('link', { name }), click)
}

test('follows a plain click without loading the page, and hears Back', () => {
  render(<Where />)

  expect(followed('Catalog')).toBe(true)
  expect(screen.getByText('At /catalog')).toBeTruthy()

  window.history.replaceState(null, '', '/daily')
  fireEvent(window, new PopStateEvent('popstate'))
  expect(screen.getByText('At /daily')).toBeTruthy()
})

test.each([
  ['with a modifier', 'Catalog', { ctrlKey: true }],
  ['with another button', 'Catalog', { button: 1 }],
  ['into the editor', 'Editor', {}],
])('leaves a click %s to the browser', (_name, link, click) => {
  render(<Where />)

  expect(followed(link, click)).toBe(false)
  expect(window.location.pathname).toBe('/')
})

test('leaves the editor by loading the page', () => {
  window.history.replaceState(null, '', '/roadmaps/aaaa')
  render(<Where />)

  expect(followed('Catalog')).toBe(false)
  expect(window.location.pathname).toBe('/roadmaps/aaaa')
})

test('moves to another page from code', () => {
  render(<Where />)
  navigate('/roadmaps')

  expect(window.location.pathname).toBe('/roadmaps')
})
