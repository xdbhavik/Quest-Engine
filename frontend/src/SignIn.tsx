import { useState, type FormEvent } from 'react'
import { ApiFailure, describe, request, type Me } from './api'

/**
 * Sends the browser's time zone, which days are counted in. The server refuses a zone it does not know, and the
 * account can be made without one.
 */
async function register(account: { email: string; username: string; password: string }) {
  const timezone = Intl.DateTimeFormat().resolvedOptions().timeZone
  try {
    await request('POST', '/api/auth/register', { ...account, timezone })
  } catch (failure) {
    const fields = failure instanceof ApiFailure ? failure.details.fields : undefined
    const onlyZone = Array.isArray(fields) && fields.every((each: { field: string }) => each.field === 'timezone')
    if (!onlyZone) throw failure
    await request('POST', '/api/auth/register', account)
  }
}

/** Sign-in and registration, shown in place of whatever page was asked for. */
export function SignIn({ onSignedIn }: { onSignedIn: (me: Me) => void | Promise<void> }) {
  const [registering, setRegistering] = useState(false)
  const [email, setEmail] = useState('')
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  async function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError('')
    try {
      // Registering does not sign in.
      if (registering) {
        await register({ email, username, password })
        // The account exists now, so a failed sign-in must not offer to register it again.
        setRegistering(false)
      }
      await onSignedIn(await request<Me>('POST', '/api/auth/login', { email, password }))
    } catch (failure) {
      setError(describe(failure))
      setBusy(false)
    }
  }

  return (
    <form onSubmit={submit} aria-labelledby="sign-in-heading">
      <h2 id="sign-in-heading">{registering ? 'Create an account' : 'Sign in'}</h2>
      <label>
        Email
        <input type="email" required autoComplete="email" value={email} onChange={(e) => setEmail(e.target.value)} />
      </label>
      {registering && (
        <label>
          Username (3 to 30 lowercase letters, digits, _ or -)
          <input required autoComplete="username" value={username} onChange={(e) => setUsername(e.target.value)} />
        </label>
      )}
      <label>
        Password
        <input
          type="password"
          required
          autoComplete={registering ? 'new-password' : 'current-password'}
          value={password}
          onChange={(e) => setPassword(e.target.value)}
        />
      </label>
      {error && <p role="alert">{error}</p>}
      <button type="submit" disabled={busy}>
        {registering ? 'Register and sign in' : 'Sign in'}
      </button>
      <button
        type="button"
        onClick={() => {
          setRegistering(!registering)
          setError('')
        }}
      >
        {registering ? 'I already have an account' : 'I need an account'}
      </button>
    </form>
  )
}
