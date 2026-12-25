import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from '../App'
import { empty, fakeServer, json, offline } from '../testServer'
import { RoadmapPage } from './RoadmapPage'
import { ann, roadmapDetail } from './testData'

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token'
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
  window.history.replaceState(null, '', '/')
})

const GET = 'GET /api/roadmaps/aaaa'
const PUT = 'PUT /api/roadmaps/aaaa/draft'

/** Whether the browser would ask before leaving. */
function warns() {
  const event = new Event('beforeunload', { cancelable: true })
  window.dispatchEvent(event)
  return event.defaultPrevented
}

const press = (name: string) => fireEvent.click(screen.getByRole('button', { name }))
const retitle = (value: string) => fireEvent.change(screen.getByLabelText('Node title'), { target: { value } })

async function edit(routes: Parameters<typeof fakeServer>[0] = {}) {
  fakeServer({ [GET]: json(roadmapDetail()), ...routes })
  const view = render(<RoadmapPage id="aaaa" me={ann} onSignedOut={vi.fn()} />)
  fireEvent.click(await screen.findByRole('button', { name: 'Edit mode: off' }))
  return view
}

test('warns only while something differs from what is saved', async () => {
  await edit()
  press('A game')
  expect(warns()).toBe(false)
  retitle('Another')
  expect(warns()).toBe(true)
  retitle('A game')
  expect(warns()).toBe(false)
})

test('still warns with edit mode off, and not after leaving the page', async () => {
  const view = await edit()
  press('A game')
  retitle('Another')
  press('Edit mode: on')
  expect(warns()).toBe(true)
  view.unmount()
  expect(warns()).toBe(false)
})

test('stops warning once saved, but not if the save fails', async () => {
  const version = roadmapDetail().latestVersion!
  await edit({ [PUT]: [offline, json({ version: { ...version, id: 'v2', versionNo: 2 }, assignedKeys: {} })] })
  press('A game')
  retitle('Another')
  press('Save')
  await screen.findByRole('alert')
  expect(warns()).toBe(true)
  press('Save')

  await screen.findByText('Saved as version 2.')
  expect(warns()).toBe(false)
})

test('signing out with unsaved changes asks first', async () => {
  window.history.replaceState(null, '', '/roadmaps/aaaa')
  const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)
  const calls = fakeServer({
    'GET /api/me': json(ann),
    'GET /api/health': json({ status: 'UP' }),
    [GET]: json(roadmapDetail()),
    'POST /api/auth/logout': empty(204),
  })
  render(<App />)
  fireEvent.click(await screen.findByRole('button', { name: 'Edit mode: off' }))
  press('A game')
  retitle('Another')
  press('Sign out')
  expect(calls.some((call) => call.method === 'POST')).toBe(false)
  expect(screen.getByLabelText<HTMLInputElement>('Node title').value).toBe('Another')
  press('Sign out')

  await screen.findByRole('heading', { name: 'Sign in' })
  expect(confirm).toHaveBeenCalledTimes(2)
  expect(warns()).toBe(false)
})
