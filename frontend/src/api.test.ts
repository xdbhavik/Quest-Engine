import { afterEach, expect, test, vi } from 'vitest'
import { ApiFailure, describe, requestAs } from './api'
import { checkRouted, empty, fakeServer, json, offline } from './testServer'

afterEach(() => {
  document.cookie = 'XSRF-TOKEN=; Max-Age=0'
  vi.unstubAllGlobals()
})

test('a change sends the CSRF token, read again each time', async () => {
  const calls = fakeServer({ 'POST /api/things': empty(204) })
  document.cookie = 'XSRF-TOKEN=first'
  await requestAs('u1', 'POST', '/api/things', { a: 1 })
  document.cookie = 'XSRF-TOKEN=second'
  await requestAs('u1', 'POST', '/api/things')

  expect(calls.map((c) => c.headers['X-XSRF-TOKEN'])).toEqual(['first', 'second'])
  expect(calls[0]!.body).toEqual({ a: 1 })
})

test('a change without a token asks for one first', async () => {
  const calls = fakeServer({
    'GET /api/me': () => {
      document.cookie = 'XSRF-TOKEN=fresh'
      return Response.json({}, { status: 401 })
    },
    'POST /api/things': empty(204),
  })
  await requestAs('u1', 'POST', '/api/things')

  expect(calls.map((c) => c.path)).toEqual(['/api/me', '/api/things'])
  expect(calls[1]!.headers['X-XSRF-TOKEN']).toBe('fresh')
})

test('a read sends no token', async () => {
  const calls = fakeServer({ 'GET /api/things': json({ ok: true }) })
  await expect(requestAs('u1', 'GET', '/api/things')).resolves.toEqual({ ok: true })
  expect(calls[0]!.headers).toEqual({ 'X-Account-Id': 'u1' })
})

test.each([
  ['the error envelope', json({ code: 'CONFLICT', message: 'Changed.', details: {} }, 409), 409, 'CONFLICT', 'Changed.'],
  ['a rate limit', json({ code: 'RATE_LIMITED', message: 'x' }, 429), 429, 'TOO_MANY_REQUESTS', /Too many attempts/],
  ['no answer', offline, 0, 'UNAVAILABLE', /unavailable/],
  ['a page that is not JSON', () => new Response('<html>', { status: 502 }), 502, 'UNAVAILABLE', /unavailable/],
])('turns %s into a failure', async (_name, answer, status, code, message) => {
  fakeServer({ 'GET /api/things': answer })
  const failure = await requestAs('u1', 'GET', '/api/things').catch((error: unknown) => error)

  expect(failure).toBeInstanceOf(ApiFailure)
  expect(failure).toMatchObject({ status, code, message: expect.stringMatching(message) })
})

test('names the fields the server refused', () => {
  const failure = new ApiFailure(400, 'VALIDATION_FAILED', 'Some fields are not valid.', {
    fields: [{ field: 'title', message: 'must not be blank' }],
  })
  expect(describe(failure)).toBe('Some fields are not valid. title must not be blank')
})

test('a call with no route is reported even though the caller sees only an unavailable server', async () => {
  fakeServer({})
  await expect(requestAs('u1', 'GET', '/api/nowhere')).rejects.toMatchObject({ code: 'UNAVAILABLE' })

  expect(checkRouted).toThrow('No route for GET /api/nowhere')
  expect(checkRouted).not.toThrow()
})
