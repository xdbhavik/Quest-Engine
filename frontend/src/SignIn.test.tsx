import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { SignIn } from './SignIn'
import { empty, fakeServer, json, offline } from './testServer'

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
  const calls = fakeServer({ 'POST /api/auth/register': empty(201), 'POST /api/auth/login': json(me) })
  const onSignedIn = vi.fn()
  render(<SignIn onSignedIn={onSignedIn} />)
  fireEvent.click(screen.getByRole('button', { name: 'I need an account' }))
  fill('Email', 'ann@example.com')
  fill(/Username/, 'ann')
  fill('Password', 'correct horse battery')
  fireEvent.click(screen.getByRole('button', { name: 'Register and sign in' }))

  await waitFor(() => expect(onSignedIn).toHaveBeenCalledWith(me))
  expect(calls.map((c) => c.path)).toEqual(['/api/auth/register', '/api/auth/login'])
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
  const calls = fakeServer({ 'POST /api/auth/register': empty(201), 'POST /api/auth/login': [offline, json(me)] })
  const onSignedIn = vi.fn()
  render(<SignIn onSignedIn={onSignedIn} />)
  fireEvent.click(screen.getByRole('button', { name: 'I need an account' }))
  fill('Email', 'ann@example.com')
  fill(/Username/, 'ann')
  fill('Password', 'correct horse battery')
  fireEvent.click(screen.getByRole('button', { name: 'Register and sign in' }))

  expect((await screen.findByRole('alert')).textContent).toMatch(/server is unavailable/)
  fireEvent.click(screen.getByRole('button', { name: 'Sign in' }))
  await waitFor(() => expect(onSignedIn).toHaveBeenCalledWith(me))
  expect(calls.map((c) => c.path)).toEqual(['/api/auth/register', '/api/auth/login', '/api/auth/login'])
})

function createAccount() {
  fireEvent.click(screen.getByRole('button', { name: 'I need an account' }))
  fill('Email', 'ann@example.com')
  fill(/Username/, 'ann')
  fill('Password', 'correct horse battery')
  fireEvent.click(screen.getByRole('button', { name: 'Register and sign in' }))
}

const refused = (field: string) =>
  json({ code: 'VALIDATION_FAILED', message: 'No.', details: { fields: [{ field, message: 'is wrong' }] } }, 400)

test("registers with the browser's time zone, and without one if the server does not know it", async () => {
  const calls = fakeServer({
    'POST /api/auth/register': [refused('timezone'), empty(201)],
    'POST /api/auth/login': json(me),
  })
  const onSignedIn = vi.fn()
  render(<SignIn onSignedIn={onSignedIn} />)
  createAccount()

  await waitFor(() => expect(onSignedIn).toHaveBeenCalledWith(me))
  expect(calls[0]!.body).toHaveProperty('timezone', Intl.DateTimeFormat().resolvedOptions().timeZone)
  expect(calls[1]!.body).not.toHaveProperty('timezone')
})

test('does not register again when something else is refused', async () => {
  const calls = fakeServer({ 'POST /api/auth/register': refused('username') })
  render(<SignIn onSignedIn={vi.fn()} />)
  createAccount()

  expect((await screen.findByRole('alert')).textContent).toMatch(/username is wrong/)
  expect(calls).toHaveLength(1)
})
