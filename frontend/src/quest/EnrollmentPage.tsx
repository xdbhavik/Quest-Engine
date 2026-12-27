import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useRef, useState, type KeyboardEvent } from 'react'
import { ApiFailure, describe, request, type EnrollmentDetail } from '../api'
import { Link } from '../router'
import { NodeDrawer, type NodeAction } from './NodeDrawer'
import { listButtonId, NodeListView } from './NodeListView'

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

export function EnrollmentPage({ id, userId, onSignedOut }: Props) {
  const client = useQueryClient()
  const path = `/api/enrollments/${encodeURIComponent(id)}`
  const found = useQuery({
    queryKey: [userId, 'enrollment', id],
    queryFn: ({ signal }) => request<EnrollmentDetail>('GET', path, undefined, signal),
  })
  const [selected, setSelected] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [newer, setNewer] = useState('')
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
    setError('')
    setNewer('')
  }

  function close() {
    if (selected) document.getElementById(listButtonId(selected))?.focus()
    select('')
  }

  async function send(method: string, to: string, body?: unknown) {
    if (sending.current) return
    sending.current = true
    setBusy(true)
    setError('')
    setNewer('')
    try {
      await request(method, `${path}${to}`, body)
    } catch (failure) {
      if (failure instanceof ApiFailure && failure.status === 401) return onSignedOut()
      setError(describe(failure))
      if (failure instanceof ApiFailure && typeof failure.details.enrollmentId === 'string') {
        setNewer(failure.details.enrollmentId)
      }
    }
    // Also after a refusal, which may mean that what is shown is out of date.
    await client.invalidateQueries({ queryKey: [userId] })
    sending.current = false
    setBusy(false)
  }

  function act(action: NodeAction) {
    const open = node!.checklist.filter((item) => !item.done).length
    if (action === 'complete' && open > 0) {
      const question = `${open} checklist ${open === 1 ? 'item is' : 'items are'} not ticked. Complete anyway?`
      if (!window.confirm(question)) return
    }
    void send('POST', `/nodes/${encodeURIComponent(node!.key)}/${action}`)
  }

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
      <div className="quest">
        <NodeListView detail={detail} selected={selected} onSelect={select} />
        {node && (
          <NodeDrawer
            detail={detail}
            node={node}
            busy={busy}
            error={error}
            onAction={act}
            onTick={(itemKey, done) => void send('PUT', `/checklist/${encodeURIComponent(itemKey)}`, { done })}
            onClose={close}
          />
        )}
      </div>
    </div>
  )
}
