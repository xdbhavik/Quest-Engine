import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { SignIn } from './SignIn'
import { empty, fakeServer, json, offline, type Call } from './testServer'

const me = { id: 'u1', username: 'ann' }

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token'
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

function fill(label: RegExp | string, value: string) {
  fireEvent.change(screen.getByLabelText(label), { target: { value } })
}

const noPolicy = json({ policy: null })

/** Registering waits until the server has said which policy there is. */
async function submitRegistration() {
  const button = await screen.findByRole<HTMLButtonElement>('button', { name: 'Register and sign in' })
  await waitFor(() => expect(button.disabled).toBe(false))
  fireEvent.click(button)
}

const posted = (calls: Call[]) => calls.filter((call) => call.method === 'POST')

function signIn() {
  fill('Email', 'ann@example.com')
  fill('Password', 'correct horse battery')
  fireEvent.click(screen.getByRole('button', { name: 'Sign in' }))
}

test('signs in with the CSRF header', async () => {
  const calls = fakeServer({ 'POST /api/auth/login': json(me) })
  const onSignedIn = vi.fn()
  render(<SignIn onSignedIn={onSignedIn} />)
  signIn()

  await waitFor(() => expect(onSignedIn).toHaveBeenCalledWith(me))
  expect(calls[0]!.headers['X-XSRF-TOKEN']).toBe('token')
  expect(calls[0]!.body).toEqual({ email: 'ann@example.com', password: 'correct horse battery' })
})

test('registers, then signs in', async () => {
  const calls = fakeServer({
    'GET /api/auth/policy': noPolicy,
    'POST /api/auth/register': empty(201),
    'POST /api/auth/login': json(me),
  })
  const onSignedIn = vi.fn()
  render(<SignIn onSignedIn={onSignedIn} />)
  fireEvent.click(screen.getByRole('button', { name: 'I need an account' }))
  fill('Email', 'ann@example.com')
  fill(/Username/, 'ann')
  fill('Password', 'correct horse battery')
  await submitRegistration()

  await waitFor(() => expect(onSignedIn).toHaveBeenCalledWith(me))
  expect(posted(calls).map((c) => c.path)).toEqual(['/api/auth/register', '/api/auth/login'])
})

test.each([
  ['wrong details', json({ code: 'UNAUTHORIZED', message: 'Wrong email or password.' }, 401), /Wrong email/],
  ['a rate limit', json({ code: 'RATE_LIMITED', message: 'x' }, 429), /Too many attempts/],
  ['a server that is down', offline, /server is unavailable/],
])('shows %s and lets the user try again', async (_name, answer, shown) => {
  fakeServer({ 'POST /api/auth/login': answer })
  const onSignedIn = vi.fn()
  render(<SignIn onSignedIn={onSignedIn} />)
  signIn()

  expect((await screen.findByRole('alert')).textContent).toMatch(shown)
  expect(screen.getByRole<HTMLButtonElement>('button', { name: 'Sign in' }).disabled).toBe(false)
  expect(onSignedIn).not.toHaveBeenCalled()
})

test('after registering, a failed sign-in leaves the form for signing in', async () => {
  const calls = fakeServer({
    'GET /api/auth/policy': noPolicy,
    'POST /api/auth/register': empty(201),
    'POST /api/auth/login': [offline, json(me)],
  })
  const onSignedIn = vi.fn()
  render(<SignIn onSignedIn={onSignedIn} />)
  fireEvent.click(screen.getByRole('button', { name: 'I need an account' }))
  fill('Email', 'ann@example.com')
  fill(/Username/, 'ann')
  fill('Password', 'correct horse battery')
  await submitRegistration()

  expect((await screen.findByRole('alert')).textContent).toMatch(/server is unavailable/)
  fireEvent.click(screen.getByRole('button', { name: 'Sign in' }))
  await waitFor(() => expect(onSignedIn).toHaveBeenCalledWith(me))
  expect(posted(calls).map((c) => c.path)).toEqual(['/api/auth/register', '/api/auth/login', '/api/auth/login'])
})

async function createAccount() {
  fireEvent.click(screen.getByRole('button', { name: 'I need an account' }))
  fill('Email', 'ann@example.com')
  fill(/Username/, 'ann')
  fill('Password', 'correct horse battery')
  await submitRegistration()
}

const refused = (field: string) =>
  json({ code: 'VALIDATION_FAILED', message: 'No.', details: { fields: [{ field, message: 'is wrong' }] } }, 400)

test("registers with the browser's time zone, and without one if the server does not know it", async () => {
  const calls = fakeServer({
    'GET /api/auth/policy': noPolicy,
    'POST /api/auth/register': [refused('timezone'), empty(201)],
    'POST /api/auth/login': json(me),
  })
  const onSignedIn = vi.fn()
  render(<SignIn onSignedIn={onSignedIn} />)
  await createAccount()

  await waitFor(() => expect(onSignedIn).toHaveBeenCalledWith(me))
  expect(posted(calls)[0]!.body).toHaveProperty('timezone', Intl.DateTimeFormat().resolvedOptions().timeZone)
  expect(posted(calls)[1]!.body).not.toHaveProperty('timezone')
})

test('does not register again when something else is refused', async () => {
  const calls = fakeServer({ 'GET /api/auth/policy': noPolicy, 'POST /api/auth/register': refused('username') })
  render(<SignIn onSignedIn={vi.fn()} />)
  await createAccount()

  expect((await screen.findByRole('alert')).textContent).toMatch(/username is wrong/)
  expect(posted(calls)).toHaveLength(1)
})

const policy = (version: number, text = `Made-up text ${version}.`) => json({ policy: { version, text } })
const checkbox = () => screen.findByRole<HTMLInputElement>('checkbox', { name: /accept the privacy policy/ })

test('without a policy the form shows none and sends none', async () => {
  const calls = fakeServer({
    'GET /api/auth/policy': noPolicy,
    'POST /api/auth/register': empty(201),
    'POST /api/auth/login': json(me),
  })
  const onSignedIn = vi.fn()
  render(<SignIn onSignedIn={onSignedIn} />)
  await createAccount()

  await waitFor(() => expect(onSignedIn).toHaveBeenCalledWith(me))
  expect(posted(calls)[0]!.body).not.toHaveProperty('acceptedPolicyVersion')
  expect(screen.queryByRole('checkbox')).toBeNull()
})

test('signing in neither asks for the policy nor shows it', () => {
  const calls = fakeServer({})
  render(<SignIn onSignedIn={vi.fn()} />)

  expect(screen.queryByRole('checkbox')).toBeNull()
  expect(calls).toHaveLength(0)
})

test('registering needs the box ticked, and sends the version that was shown', async () => {
  const calls = fakeServer({
    'GET /api/auth/policy': policy(3, 'Made-up text.\n<b>Not markup</b>'),
    'POST /api/auth/register': [refused('timezone'), empty(201)],
    'POST /api/auth/login': json(me),
  })
  const onSignedIn = vi.fn()
  render(<SignIn onSignedIn={onSignedIn} />)
  await createAccount()

  const region = screen.getByRole('region', { name: /Privacy policy and terms, version 3/ })
  expect(region.textContent).toContain('Made-up text.\n<b>Not markup</b>')
  expect(region.querySelector('b')).toBeNull()
  const box = await checkbox()
  expect(box.checked).toBe(false)
  expect(box.required).toBe(true)
  expect(posted(calls)).toHaveLength(0)

  fireEvent.click(box)
  await submitRegistration()
  await waitFor(() => expect(onSignedIn).toHaveBeenCalledWith(me))
  // Also the second time, when the time zone was refused.
  expect(posted(calls)[0]!.body).toHaveProperty('acceptedPolicyVersion', 3)
  expect(posted(calls)[1]!.body).toHaveProperty('acceptedPolicyVersion', 3)
})

test('a policy that changed meanwhile is shown and has to be accepted afresh', async () => {
  const calls = fakeServer({
    'GET /api/auth/policy': [policy(1), policy(2)],
    'POST /api/auth/register': json({ code: 'POLICY_CHANGED', message: 'The privacy policy has changed.' }, 409),
  })
  render(<SignIn onSignedIn={vi.fn()} />)
  fireEvent.click(screen.getByRole('button', { name: 'I need an account' }))
  fireEvent.click(await checkbox())
  fill('Email', 'ann@example.com')
  fill(/Username/, 'ann')
  fill('Password', 'correct horse battery')
  await submitRegistration()

  expect(await screen.findByText('Made-up text 2.')).toBeTruthy()
  expect(screen.queryByText('Made-up text 1.')).toBeNull()
  expect((await checkbox()).checked).toBe(false)
  expect(screen.getByRole('alert').textContent).toMatch(/has changed/)
  await submitRegistration()
  expect(posted(calls)).toHaveLength(1)
})

test('nobody registers while the policy cannot be read, and it can be asked for again', async () => {
  fakeServer({ 'GET /api/auth/policy': [offline, policy(1)] })
  render(<SignIn onSignedIn={vi.fn()} />)
  fireEvent.click(screen.getByRole('button', { name: 'I need an account' }))

  expect((await screen.findByRole('alert')).textContent).toMatch(/server is unavailable/)
  expect(screen.getByRole<HTMLButtonElement>('button', { name: 'Register and sign in' }).disabled).toBe(true)

  fireEvent.click(screen.getByRole('button', { name: 'Load the privacy policy again' }))
  expect(await checkbox()).toBeTruthy()
  expect(screen.queryByRole('alert')).toBeNull()
})
