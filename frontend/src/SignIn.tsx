import { useState, type FormEvent } from 'react'
import { describe, request, type Me } from './api'

/** Sign-in and registration. Package 1.11 replaces it with the real pages. */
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
        await request('POST', '/api/auth/register', { email, username, password })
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
