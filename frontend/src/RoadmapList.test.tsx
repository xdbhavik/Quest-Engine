import { QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render as mount, screen, waitFor } from '@testing-library/react'
import type { ReactElement } from 'react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { createQueryClient } from './queries'
import { RoadmapList } from './RoadmapList'
import { empty, fakeServer, json, offline } from './testServer'

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token'
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
})

/** Renders with a cache of its own, which reports a session that has ended. */
function render(page: ReactElement, onUnauthorized: () => void = () => {}) {
  return mount(<QueryClientProvider client={createQueryClient(onUnauthorized)}>{page}</QueryClientProvider>)
}

const ann = { id: 'u1', username: 'ann' }
const none = { roadmaps: [], page: 0, hasMore: false }

function roadmap(id: string, title: string, latestVersionNo: number | null) {
  return { id, title, latestVersionNo }
}

test('lists roadmaps as links, with markup left inert', async () => {
  fakeServer({
    'GET /api/roadmaps?page=0': json({
      roadmaps: [roadmap('a', '<img src=x onerror=alert(1)>', 2), roadmap('b', 'Draft', null)],
      page: 0,
      hasMore: false,
    }),
  })
  const view = render(<RoadmapList me={ann} onUserChanged={vi.fn()} onSignedOut={vi.fn()} />)

  const link = await screen.findByRole('link', { name: '<img src=x onerror=alert(1)>' })
  expect(link.getAttribute('href')).toBe('/roadmaps/a')
  expect(view.container.querySelector('img')).toBeNull()
  expect(screen.getByText('(not saved yet)', { exact: false })).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Older' })).toBeNull()
  const start = screen.getByRole('link', { name: 'Start <img src=x onerror=alert(1)>' })
  expect(start.getAttribute('href')).toBe('/roadmaps/a/enroll')
  expect(screen.queryByRole('link', { name: 'Start Draft' })).toBeNull()
})

test('pages through older roadmaps', async () => {
  fakeServer({
    'GET /api/roadmaps?page=0': json({ roadmaps: [roadmap('a', 'New one', 1)], page: 0, hasMore: true }),
    'GET /api/roadmaps?page=1': json({ roadmaps: [roadmap('b', 'Old one', 1)], page: 1, hasMore: false }),
  })
  render(<RoadmapList me={ann} onUserChanged={vi.fn()} onSignedOut={vi.fn()} />)
  fireEvent.click(await screen.findByRole('button', { name: 'Older' }))

  await screen.findByRole('link', { name: 'Old one' })
  expect(screen.getByRole('button', { name: 'Newer' })).toBeTruthy()
})

test('creates a roadmap and opens it', async () => {
  const calls = fakeServer({
    'GET /api/roadmaps?page=0': json(none),
    'GET /api/me': json(ann),
    'POST /api/roadmaps': json({ id: 'new-id' }, 201),
  })
  const open = vi.fn()
  render(<RoadmapList me={ann} onUserChanged={vi.fn()} onSignedOut={vi.fn()} open={open} />)
  fireEvent.change(screen.getByLabelText('Title'), { target: { value: 'Learn C++' } })
  fireEvent.click(screen.getByRole('button', { name: 'Create' }))

  await waitFor(() => expect(open).toHaveBeenCalledWith('/roadmaps/new-id'))
  const post = calls.find((c) => c.method === 'POST')!
  expect(post.headers['X-XSRF-TOKEN']).toBe('token')
  expect(post.body).toEqual({ title: 'Learn C++', goalText: '' })
})

test.each([
  ['the server is down', offline, /server is unavailable/],
  ['there were too many requests', json({ code: 'RATE_LIMITED', message: 'x' }, 429), /Too many attempts/],
])('says that %s', async (_name, answer, shown) => {
  fakeServer({ 'GET /api/roadmaps?page=0': answer })
  render(<RoadmapList me={ann} onUserChanged={vi.fn()} onSignedOut={vi.fn()} />)

  expect((await screen.findByRole('alert')).textContent).toMatch(shown)
})

test('goes back to signing in when the session has ended', async () => {
  fakeServer({ 'GET /api/roadmaps?page=0': json({ code: 'UNAUTHORIZED', message: 'x' }, 401) })
  const onSignedOut = vi.fn()
  render(<RoadmapList me={ann} onUserChanged={vi.fn()} onSignedOut={vi.fn()} />, onSignedOut)

  await waitFor(() => expect(onSignedOut).toHaveBeenCalled())
})

const one = (title: string, changes: object = {}) =>
  json({ roadmaps: [{ ...roadmap('a', title, 1), goalText: 'Old goal', ...changes }], page: 0, hasMore: false })

function show(onSignedOut = vi.fn()) {
  render(<RoadmapList me={ann} onUserChanged={vi.fn()} onSignedOut={onSignedOut} />, onSignedOut)
}

const press = async (name: string) => fireEvent.click(await screen.findByRole('button', { name }))

test('renames a roadmap and reads the list again', async () => {
  const calls = fakeServer({
    'GET /api/roadmaps?page=0': [one('Old'), one('New')],
    'PATCH /api/roadmaps/a': json({ id: 'a' }),
  })
  show()
  await press('Rename Old')
  fireEvent.change(screen.getByLabelText('New title'), { target: { value: 'New' } })
  fireEvent.change(screen.getByLabelText('New goal (optional)'), { target: { value: '' } })
  await press('Save name')

  await screen.findByRole('link', { name: 'New' })
  expect(calls.find((c) => c.method === 'PATCH')!.body).toEqual({ title: 'New', goalText: '' })
  await waitFor(() => expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Rename New' })))
})

test('a refused rename keeps what was typed, and cancelling drops it', async () => {
  fakeServer({
    'GET /api/roadmaps?page=0': one('Old'),
    'PATCH /api/roadmaps/a': json({ code: 'VALIDATION_FAILED', message: 'Not valid.' }, 400),
  })
  show()
  await press('Rename Old')
  fireEvent.change(screen.getByLabelText('New title'), { target: { value: '   ' } })
  await press('Save name')

  expect((await screen.findByRole('alert')).textContent).toBe('Not valid.')
  expect(screen.getByLabelText<HTMLInputElement>('New title').value).toBe('   ')
  await press('Cancel')
  expect(screen.queryByRole('alert')).toBeNull()
  expect(screen.getByRole('link', { name: 'Old' })).toBeTruthy()
})

test('deletes only after being told to', async () => {
  const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)
  const calls = fakeServer({
    'GET /api/roadmaps?page=0': [one('Old'), json(none)],
    'DELETE /api/roadmaps/a': empty(204),
  })
  show()
  await press('Delete Old')
  expect(calls.some((c) => c.method === 'DELETE')).toBe(false)
  await press('Delete Old')

  await screen.findByText('No roadmaps here yet.')
  expect(confirm).toHaveBeenCalledTimes(2)
  expect(document.activeElement).toBe(screen.getByRole('heading', { name: 'My roadmaps' }))
})

test('keeps the roadmap and says why when deleting fails', async () => {
  vi.spyOn(window, 'confirm').mockReturnValue(true)
  fakeServer({ 'GET /api/roadmaps?page=0': one('Old'), 'DELETE /api/roadmaps/a': offline })
  show()
  await press('Delete Old')

  expect((await screen.findByRole('alert')).textContent).toMatch(/server is unavailable/)
  expect(screen.getByRole('link', { name: 'Old' })).toBeTruthy()
})

test.each([
  ['renaming', 'PATCH /api/roadmaps/a', 'Rename Old', 'Save name'],
  ['deleting', 'DELETE /api/roadmaps/a', 'Delete Old', null],
])('goes back to signing in when the session ended before %s', async (_name, route, first, second) => {
  vi.spyOn(window, 'confirm').mockReturnValue(true)
  fakeServer({ 'GET /api/roadmaps?page=0': one('Old'), [route]: json({ code: 'UNAUTHORIZED', message: 'x' }, 401) })
  const onSignedOut = vi.fn()
  show(onSignedOut)
  await press(first)
  if (second) await press(second)

  await waitFor(() => expect(onSignedOut).toHaveBeenCalled())
})
