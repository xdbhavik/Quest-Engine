import { useState, type FormEvent } from 'react'
import { ApiFailure, describe, request, type Me, type Policy } from './api'

/**
 * Sends the browser's time zone, which days are counted in. The server refuses a zone it does not know, and the
 * account can be made without one.
 */
async function register(account: {
  email: string
  username: string
  password: string
  /** Left out while there is no policy to accept. */
  acceptedPolicyVersion?: number
}) {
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
  // Null means the server has no policy to accept. Until it has answered, nobody can register.
  const [policy, setPolicy] = useState<Policy | null | 'loading' | 'failed'>('loading')
  // The version that was ticked, so that a tick never counts for another text.
  const [acceptedVersion, setAcceptedVersion] = useState<number>()
  const shown = typeof policy === 'object' ? policy : null

  async function loadPolicy() {
    setPolicy('loading')
    try {
      setPolicy((await request<{ policy: Policy | null }>('GET', '/api/auth/policy')).policy)
    } catch (failure) {
      setPolicy('failed')
      setError(describe(failure))
    }
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError('')
    try {
      // Registering does not sign in.
      if (registering) {
        await register({ email, username, password, acceptedPolicyVersion: shown?.version })
        // The account exists now, so a failed sign-in must not offer to register it again.
        setRegistering(false)
      }
      await onSignedIn(await request<Me>('POST', '/api/auth/login', { email, password }))
    } catch (failure) {
      setError(describe(failure))
      setBusy(false)
      if (failure instanceof ApiFailure && failure.code === 'POLICY_CHANGED') await loadPolicy()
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
      {registering && shown && (
        <>
          <section className="policy" tabIndex={0} aria-labelledby="policy-heading">
            <h3 id="policy-heading">Privacy policy and terms, version {shown.version}</h3>
            <p className="description">{shown.text}</p>
          </section>
          <label>
            <input
              type="checkbox"
              required
              checked={acceptedVersion === shown.version}
              onChange={(e) => setAcceptedVersion(e.target.checked ? shown.version : undefined)}
            />{' '}
            I have read and accept the privacy policy and terms
          </label>
        </>
      )}
      {registering && policy === 'loading' && <p role="status">Loading the privacy policy…</p>}
      {error && <p role="alert">{error}</p>}
      {registering && policy === 'failed' && (
        <button
          type="button"
          onClick={() => {
            setError('')
            void loadPolicy()
          }}
        >
          Load the privacy policy again
        </button>
      )}
      <button type="submit" disabled={busy || (registering && typeof policy === 'string')}>
        {registering ? 'Register and sign in' : 'Sign in'}
      </button>
      <button
        type="button"
        onClick={() => {
          setRegistering(!registering)
          setError('')
          if (!registering) void loadPolicy()
        }}
      >
        {registering ? 'I already have an account' : 'I need an account'}
      </button>
    </form>
  )
}
