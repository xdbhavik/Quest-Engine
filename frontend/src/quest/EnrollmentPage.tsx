import { useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query'
import { useState, type KeyboardEvent } from 'react'
import { ApiFailure, describe, requestAs, type EnrollmentDetail } from '../api'
import { Schedule, type ScheduleChange } from '../enroll/Schedule'
import { Link } from '../router'
import { useLive } from '../useLive'
import { NodeDrawer, type NodeAction } from './NodeDrawer'
import { listButtonId, NodeListView } from './NodeListView'
import { completed, ticked } from './optimistic'
import { SkillTree, treeNodeId } from './SkillTree'

interface Props {
  id: string
  userId: string
  onSignedOut: () => void
}

const statusNotes: Partial<Record<EnrollmentDetail['status'], string>> = {
  PAUSED: 'This quest is paused.',
  COMPLETED: 'You have reached every required goal of this quest.',
  ABANDONED: 'You abandoned this quest. It can no longer be worked on.',
}

/**
 * The enrollments with a change on its way: one at a time for each (§12), also after the page was left and opened again,
 * so that no prediction is made on top of another.
 */
const changing = new WeakMap<QueryClient, Map<string, Promise<void>>>()

/** For each enrollment with a change on its way, a promise kept once it is answered. */
function changingIn(client: QueryClient): Map<string, Promise<void>> {
  const found = changing.get(client) ?? new Map<string, Promise<void>>()
  changing.set(client, found)
  return found
}

/** A graph is hard to use on a narrow screen, so the list comes first there (§12). */
const NARROW = '(max-width: 48rem)'

export function EnrollmentPage({ id, userId, onSignedOut }: Props) {
  const client = useQueryClient()
  const path = `/api/enrollments/${encodeURIComponent(id)}`
  const found = useQuery({
    queryKey: [userId, 'enrollment', id],
    queryFn: ({ signal }) => requestAs<EnrollmentDetail>(userId, 'GET', path, undefined, signal),
  })
  const [selected, setSelected] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  /** Why the last change was refused, and by which part of the page it was asked. */
  const [refusal, setRefusal] = useState({ from: 'step', message: '' })
  const [newer, setNewer] = useState('')
  const [view, setView] = useState<'graph' | 'list'>(() => (window.matchMedia?.(NARROW).matches ? 'list' : 'graph'))
  const [undrawn, setUndrawn] = useState(false)
  const live = useLive()

  const detail = found.data
  if (!detail) {
    if (found.isError) return <p role="alert">{describe(found.error)}</p>
    return <p>Loading the quest…</p>
  }
  const node = detail.nodes.find((each) => each.key === selected)

  function select(key: string) {
    setSelected(key)
    setRefusal({ from: 'step', message: '' })
    setNewer('')
  }

  function close() {
    if (selected) {
      const opener = view === 'graph' ? treeNodeId(selected) : listButtonId(selected)
      document.getElementById(opener)?.focus()
    }
    select('')
  }

  /**
   * Sends a change, showing what `predict` expects of it until the server has answered. Answers whether it was made.
   */
  async function send(
    from: 'step' | 'schedule',
    method: string,
    to: string,
    body?: unknown,
    predict?: (now: EnrollmentDetail) => EnrollmentDetail,
  ) {
    const inFlight = changingIn(client)
    const own = `${userId} ${id}`
    const running = inFlight.get(own)
    if (running) {
      const waiting = { from, message: 'Your last change is still being saved. Try again in a moment.' }
      setRefusal(waiting)
      // Gone once that change is answered, unless something else is said by then.
      void running.then(() => setRefusal((now) => (now === waiting ? { from, message: '' } : now)))
      return false
    }
    let finished = () => {}
    inFlight.set(own, new Promise<void>((done) => (finished = done)))
    let made = true
    setBusy(true)
    setRefusal({ from, message: '' })
    setNewer('')
    const key = [userId, 'enrollment', id]
    let before: EnrollmentDetail | undefined
    let predicted: EnrollmentDetail | undefined
    try {
      if (predict) {
        // A read still on its way was asked before this change, and would undo the prediction.
        await client.cancelQueries({ queryKey: key })
        before = client.getQueryData<EnrollmentDetail>(key)
        if (before) predicted = client.setQueryData<EnrollmentDetail>(key, predict(before))
      }
      try {
        await requestAs(userId, method, `${path}${to}`, body)
      } catch (failure) {
        made = false
        // Taken back only if the prediction is still what is held: not over a newer read, nor after signing out.
        if (predicted) client.setQueryData<EnrollmentDetail>(key, (now) => (now === predicted ? before : now))
        if (failure instanceof ApiFailure && failure.status === 401) {
          if (live()) onSignedOut()
          return made
        }
        setRefusal({ from, message: describe(failure) })
        if (failure instanceof ApiFailure && typeof failure.details.enrollmentId === 'string') {
          setNewer(failure.details.enrollmentId)
        }
      }
      // Also after a refusal, which may mean that what is shown is out of date.
      await client.invalidateQueries({ queryKey: [userId] })
    } finally {
      inFlight.delete(own)
      finished()
    }
    setBusy(false)
    return made
  }

  function abandon() {
    const question = `Abandon "${detail!.title}"? It cannot be taken up again. XP already earned is kept.`
    if (window.confirm(question)) void send('schedule', 'PATCH', '', { status: 'ABANDONED' })
  }

  function act(action: NodeAction) {
    const open = node!.checklist.filter((item) => !item.done).length
    if (action === 'complete' && open > 0) {
      const question = `${open} checklist ${open === 1 ? 'item is' : 'items are'} not ticked. Complete anyway?`
      if (!window.confirm(question)) return
    }
    // Reopen takes Complete's place, so the second click of a double click lands on it.
    if (action === 'reopen') {
      const question = `Reopen "${node!.title}"? Steps that need it may be locked again. XP already earned is kept.`
      if (!window.confirm(question)) return
    }
    const key = node!.key
    const predict = action === 'complete' ? (now: EnrollmentDetail) => completed(now, key) : undefined
    void send('step', 'POST', `/nodes/${encodeURIComponent(key)}/${action}`, undefined, predict)
  }

  function tick(itemKey: string, done: boolean) {
    const path = `/checklist/${encodeURIComponent(itemKey)}`
    void send('step', 'PUT', path, { done }, (now) => ticked(now, itemKey, done))
  }

  function show(chosen: 'graph' | 'list') {
    setView(chosen)
    setUndrawn(false)
  }

  function graphFailed() {
    setView('list')
    setUndrawn(true)
  }

  const viewButton = (chosen: 'graph' | 'list', name: string) => (
    <button type="button" aria-pressed={view === chosen} onClick={() => show(chosen)}>
      {name}
    </button>
  )

  function escape(event: KeyboardEvent) {
    if (event.key === 'Escape' && node) close()
  }

  return (
    <div onKeyDown={escape}>
      <h2>{detail.title}</h2>
      {statusNotes[detail.status] && <p>{statusNotes[detail.status]}</p>}
      {found.isError && <p role="alert">{describe(found.error)}</p>}
      {newer && (
        <p>
          <Link href={`/enrollments/${newer}`}>Go to the newer quest</Link>
        </p>
      )}
      {detail.status === 'ACTIVE' && (
        <Schedule
          detail={detail}
          busy={busy}
          error={refusal.from === 'schedule' ? refusal.message : ''}
          onChange={(change: ScheduleChange) => send('schedule', 'PATCH', '', change)}
          onAbandon={abandon}
        />
      )}
      <div role="group" aria-label="Show the steps as">
        {viewButton('graph', 'Graph')}
        {viewButton('list', 'List')}
      </div>
      {undrawn && <p role="alert">The skill tree could not be drawn, so the steps are listed.</p>}
      <div className="quest">
        {view === 'graph' ? (
          <SkillTree detail={detail} selected={selected} onSelect={select} onFail={graphFailed} />
        ) : (
          <NodeListView detail={detail} selected={selected} onSelect={select} />
        )}
        {node && (
          <NodeDrawer
            detail={detail}
            node={node}
            busy={busy}
            error={refusal.from === 'step' ? refusal.message : ''}
            onAction={act}
            onTick={tick}
            onClose={close}
          />
        )}
      </div>
    </div>
  )
}
