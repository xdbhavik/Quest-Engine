import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import {
  ApiFailure,
  describe,
  request,
  requestAs,
  type Account,
  type Enrollment,
  type Me,
  type RoadmapDetail,
  type StartingLevel,
} from '../api'
import { NumberField } from '../editor/NumberField'
import { meKey, setMe } from '../queries'
import { Link, navigate } from '../router'
import { useLive } from '../useLive'
import { askable, counted, ready } from './placement'

interface Props {
  id: string
  me: Account
  /** Called when another account has signed in since, for example in another tab. */
  onUserChanged: (who: Me) => void
  onSignedOut: () => void
}

/** "Start This Quest": starting level, placement, time and resource limits. */
export function EnrollPage({ id, me, onUserChanged, onSignedOut }: Props) {
  const client = useQueryClient()
  const live = useLive()
  // The version shown is the one enrolled in, so it is not read again behind the form.
  const found = useQuery({
    queryKey: [me.id, 'roadmap', id],
    queryFn: ({ signal }) => requestAs<RoadmapDetail>(me.id, 'GET', `/api/roadmaps/${encodeURIComponent(id)}`, undefined, signal),
    staleTime: Infinity,
    gcTime: 0,
  })
  const [level, setLevel] = useState<StartingLevel>('BEGINNER')
  const [confirmed, setConfirmed] = useState<ReadonlySet<string>>(new Set<string>())
  // Null until typed in, so that an untouched field follows the account and is never sent back over it.
  const [typedAccountMinutes, setAccountMinutes] = useState<number | null>(null)
  const accountMinutes = typedAccountMinutes ?? me.dailyBudgetMinutes
  const [minutes, setMinutes] = useState(me.dailyBudgetMinutes)
  const [targetDate, setTargetDate] = useState('')
  const [freeOnly, setFreeOnly] = useState(false)
  const [language, setLanguage] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  /** Set when a quest in this roadmap is already running. */
  const [existing, setExisting] = useState('')

  const roadmap = found.data
  if (found.isError && !roadmap) return <p role="alert">{describe(found.error)}</p>
  if (!roadmap) return <p>Loading the roadmap…</p>
  const version = roadmap.latestVersion
  if (!version) {
    return (
      <p>
        This roadmap has no saved version yet, so it cannot be started. <Link href={`/roadmaps/${id}`}>Open it</Link>
      </p>
    )
  }

  const asked = askable(version, roadmap.placement, level)
  const kept = counted(asked, confirmed, version.edges)
  const titles = new Map(version.nodes.map((node) => [node.key, node.title]))

  function confirm(key: string, yes: boolean) {
    const next = new Set(kept)
    if (yes) next.add(key)
    else next.delete(key)
    setConfirmed(counted(asked, next, version!.edges))
  }

  async function enroll(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError('')
    setExisting('')
    try {
      const who = await request<Me>('GET', '/api/me')
      if (!live()) return
      if (who.id !== me.id) return onUserChanged(who)
      if (typedAccountMinutes !== null && typedAccountMinutes !== me.dailyBudgetMinutes) {
        const account = await requestAs<Account>(me.id, 'PATCH', '/api/me', { dailyBudgetMinutes: accountMinutes })
        // Also if the page was left, or the budget shown later is the old one. Not after signing out, nor if another
        // account has been read in the meantime.
        if (client.getQueryData<Account | null>(meKey)?.id === account.id) await setMe(client, account)
      }
      const made = await requestAs<Enrollment>(me.id, 'POST', `/api/roadmaps/${encodeURIComponent(id)}/enroll`, {
        versionId: version!.id,
        startingLevel: level,
        confirmedNodeKeys: [...kept],
        dailyMinutes: minutes,
        targetDate: targetDate || null,
        freeOnly,
        language: language.trim() || null,
      })
      await client.invalidateQueries({ queryKey: [me.id] })
      if (live()) navigate(`/enrollments/${made.id}`)
    } catch (failure) {
      if (failure instanceof ApiFailure && failure.status === 401) return onSignedOut()
      setBusy(false)
      if (failure instanceof ApiFailure && typeof failure.details.enrollmentId === 'string') {
        setExisting(failure.details.enrollmentId)
      }
      if (failure instanceof ApiFailure && failure.details.latestVersionId !== undefined) {
        // Ticks made for the old version are not carried to the new one.
        setConfirmed(new Set())
        await found.refetch()
        setError(`${failure.message} The new version is shown now. Check your answers and start again.`)
        return
      }
      setError(describe(failure))
    }
  }

  return (
    <>
      <h2>Start: {roadmap.title}</h2>
      {roadmap.goalText && <p className="description">{roadmap.goalText}</p>}
      <form onSubmit={enroll} aria-label="Start this quest">
        <label>
          Your starting level
          <select value={level} onChange={(e) => setLevel(e.target.value as StartingLevel)}>
            <option value="BEGINNER">Beginner</option>
            <option value="INTERMEDIATE">Intermediate</option>
            <option value="ADVANCED">Advanced</option>
          </select>
        </label>
        {asked.length > 0 && (
          <fieldset>
            <legend>What do you already know?</legend>
            <p>What you confirm is skipped. It earns no XP.</p>
            {asked.map((each) => {
              const open = ready(each.nodeKey, kept, version.edges)
              const needs = version.edges
                .filter((edge) => edge.to === each.nodeKey && !kept.has(edge.from))
                .map((edge) => titles.get(edge.from))
              return (
                <div key={each.nodeKey}>
                  <label>
                    <input
                      type="checkbox"
                      checked={kept.has(each.nodeKey)}
                      disabled={!open}
                      onChange={(e) => confirm(each.nodeKey, e.target.checked)}
                    />{' '}
                    {each.question}
                  </label>
                  {!open && <p className="mark">First confirm: {needs.join(', ')}</p>}
                </div>
              )
            })}
          </fieldset>
        )}
        <NumberField label="Minutes a day for this quest" value={minutes} min={1} max={1440} onChange={setMinutes} />
        <NumberField
          label="Minutes a day across all your quests (saved to your account)"
          value={accountMinutes}
          min={1}
          max={1440}
          onChange={setAccountMinutes}
        />
        {minutes > accountMinutes && (
          <p>Your schedule will be worked out at {accountMinutes} minutes a day, the lower of the two.</p>
        )}
        <label>
          Target date (optional)
          <input type="date" value={targetDate} onChange={(e) => setTargetDate(e.target.value)} />
        </label>
        <label>
          <input type="checkbox" checked={freeOnly} onChange={(e) => setFreeOnly(e.target.checked)} /> Only free
          resources
        </label>
        <label>
          Resource language, such as en (optional)
          <input
            maxLength={35}
            pattern="[A-Za-z]{2,3}(-[A-Za-z0-9]{1,8})*"
            value={language}
            onChange={(e) => setLanguage(e.target.value)}
          />
        </label>
        {error && <p role="alert">{error}</p>}
        {existing && (
          <p>
            <Link href={`/enrollments/${existing}`}>Go to your quest in this roadmap</Link>
          </p>
        )}
        <button type="submit" disabled={busy || Number.isNaN(minutes) || Number.isNaN(accountMinutes)}>
          Start this quest
        </button>
      </form>
    </>
  )
}
