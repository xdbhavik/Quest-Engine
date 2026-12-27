import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from '../App'
import type { EnrollmentDetail, Pace } from '../api'
import { enrollmentDetail } from '../quest/testData'
import { fakeServer, json } from '../testServer'

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token'
  window.history.replaceState(null, '', '/enrollments/e1')
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  vi.restoreAllMocks()
  window.history.replaceState(null, '', '/')
})

const account = { id: 'u1', username: 'ann', dailyBudgetMinutes: 60, xp: { total: 0, level: 1 } }

function quest(pace: Partial<Pace> = {}, changes: Partial<EnrollmentDetail> = {}) {
  const detail = enrollmentDetail({ targetDate: '2027-01-01', ...changes })
  return { ...detail, pace: { ...detail.pace, ...pace } }
}

const short = quest({ shortfallMinutes: 40, earliestDate: '2027-02-01', goalsThatFit: ['n2'] })

function open(answers: object[], routes: Parameters<typeof fakeServer>[0] = {}) {
  const calls = fakeServer({
    'GET /api/health': json({ status: 'UP' }),
    'GET /api/me': json(account),
    'GET /api/enrollments/e1': answers.map((each) => json(each)),
    'PATCH /api/enrollments/e1': json({}),
    ...routes,
  })
  render(<App />)
  return calls
}

const schedule = async () => within((await screen.findByRole('heading', { name: 'Schedule' })).parentElement!)
const patched = (calls: ReturnType<typeof open>) => calls.filter((c) => c.method === 'PATCH').map((c) => c.body)

test('reports a shortfall and offers the later date and the goals that fit', async () => {
  const calls = open([short, quest({}, { targetDate: '2027-02-01' })])
  const part = await schedule()
  part.getByText('40 minutes do not fit before your target date.')
  part.getByText(/Each of these goals would fit on its own: A game/)
  fireEvent.click(part.getByRole('button', { name: 'Move the target date to 2027-02-01' }))

  await waitFor(() => expect(screen.queryByText(/do not fit/)).toBeNull())
  expect(patched(calls)).toEqual([{ targetDate: '2027-02-01' }])
})

test('offers no date when none that can be set is late enough', async () => {
  open([quest({ shortfallMinutes: 40 })])
  const part = await schedule()

  part.getByText('No target date that can be set is late enough.')
  part.getByText('No required goal would fit on its own.')
  expect(part.queryByRole('button', { name: /Move the target/ })).toBeNull()
})

test('sends only what was changed, and clears an emptied date', async () => {
  const calls = open([quest()])
  const part = await schedule()
  fireEvent.click(part.getByRole('button', { name: 'Save the schedule' }))
  expect(patched(calls)).toEqual([])
  fireEvent.change(part.getByLabelText('Target date (empty for none)'), { target: { value: '' } })
  fireEvent.click(part.getByRole('button', { name: 'Save the schedule' }))

  await waitFor(() => expect(patched(calls)).toEqual([{ clearTargetDate: true }]))
})

test('keeps what was typed when the change is refused', async () => {
  open([quest()], { 'PATCH /api/enrollments/e1': json({ code: 'CONFLICT', message: 'No longer active.' }, 409) })
  const part = await schedule()
  const minutes = part.getByLabelText<HTMLInputElement>('Minutes a day for this quest')
  fireEvent.change(minutes, { target: { value: '15' } })
  fireEvent.click(part.getByRole('button', { name: 'Save the schedule' }))

  expect((await part.findByRole('alert')).textContent).toBe('No longer active.')
  expect(minutes.value).toBe('15')
})

test('abandons only once confirmed', async () => {
  const calls = open([quest(), quest({}, { status: 'ABANDONED' })])
  const ask = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValue(true)
  const part = await schedule()
  fireEvent.click(part.getByRole('button', { name: 'Abandon this quest' }))
  expect(patched(calls)).toEqual([])
  fireEvent.click(part.getByRole('button', { name: 'Abandon this quest' }))

  await screen.findByText(/You abandoned this quest/)
  expect(patched(calls)).toEqual([{ status: 'ABANDONED' }])
  expect(screen.queryByRole('heading', { name: 'Schedule' })).toBeNull()
  expect(ask).toHaveBeenCalledTimes(2)
})
