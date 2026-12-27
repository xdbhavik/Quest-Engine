import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useRef, useState, type KeyboardEvent } from 'react'
import { ApiFailure, describe, requestAs, type EnrollmentDetail } from '../api'
import { Schedule, type ScheduleChange } from '../enroll/Schedule'
import { Link } from '../router'
import { NodeDrawer, type NodeAction } from './NodeDrawer'
import { listButtonId, NodeListView } from './NodeListView'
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
  // One change at a time, also for two clicks before the page is drawn again.
  const sending = useRef(false)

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

  /** Answers whether the change was made. */
  async function send(from: 'step' | 'schedule', method: string, to: string, body?: unknown) {
    if (sending.current) return false
    sending.current = true
    let made = true
    setBusy(true)
    setRefusal({ from, message: '' })
    setNewer('')
    try {
      await requestAs(userId, method, `${path}${to}`, body)
    } catch (failure) {
      made = false
      if (failure instanceof ApiFailure && failure.status === 401) {
        onSignedOut()
        return made
      }
      setRefusal({ from, message: describe(failure) })
      if (failure instanceof ApiFailure && typeof failure.details.enrollmentId === 'string') {
        setNewer(failure.details.enrollmentId)
      }
    }
    // Also after a refusal, which may mean that what is shown is out of date.
    await client.invalidateQueries({ queryKey: [userId] })
    sending.current = false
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
    void send('step', 'POST', `/nodes/${encodeURIComponent(node!.key)}/${action}`)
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
            onTick={(itemKey, done) =>
              void send('step', 'PUT', `/checklist/${encodeURIComponent(itemKey)}`, { done })
            }
            onClose={close}
          />
        )}
      </div>
    </div>
  )
}
