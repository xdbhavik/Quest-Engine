import { useState, type FormEvent } from 'react'
import type { EnrollmentDetail } from '../api'
import { NumberField } from '../editor/NumberField'

/** What `PATCH /api/enrollments/{id}` takes to change the schedule. A field left out stays as it is. */
export interface ScheduleChange {
  dailyMinutes?: number
  targetDate?: string
  clearTargetDate?: boolean
}

interface Props {
  detail: EnrollmentDetail
  busy: boolean
  error: string
  /** Answers whether the change was made. */
  onChange: (change: ScheduleChange) => Promise<boolean>
  onAbandon: () => void
}

/** How the work left spreads over the days, what does not fit, and what can be changed about it. */
export function Schedule({ detail, busy, error, onChange, onAbandon }: Props) {
  const { pace, targetDate } = detail
  // Null until typed in, so that the field follows what the server holds.
  const [minutes, setMinutes] = useState<number | null>(null)
  const [date, setDate] = useState<string | null>(null)
  const titles = new Map(detail.nodes.map((node) => [node.key, node.title]))

  const change: ScheduleChange = {}
  if (minutes !== null && minutes !== detail.dailyMinutes) change.dailyMinutes = minutes
  if (date !== null && date !== (targetDate ?? '')) {
    if (date === '') change.clearTargetDate = true
    else change.targetDate = date
  }

  async function save(event: FormEvent) {
    event.preventDefault()
    if (Object.keys(change).length === 0) return
    if (!(await onChange(change))) return
    setMinutes(null)
    setDate(null)
  }

  return (
    <section aria-labelledby="schedule-heading">
      <h3 id="schedule-heading">Schedule</h3>
      <p>
        {pace.requiredMinutes} minutes of work left, at {pace.dailyMinutes} minutes a day.
        {pace.requiredMinutes > 0 && ` Finished by ${pace.finishDate}.`}
        {targetDate && ` Target date ${targetDate}.`}
      </p>
      {pace.dailyMinutes < detail.dailyMinutes && (
        <p>Your account allows {pace.dailyMinutes} minutes a day, so the schedule uses that.</p>
      )}
      {pace.shortfallMinutes > 0 && (
        <div className="warning">
          <p>
            <strong>{pace.shortfallMinutes} minutes do not fit before your target date.</strong>
          </p>
          {pace.earliestDate ? (
            <button type="button" aria-disabled={busy} onClick={() => void onChange({ targetDate: pace.earliestDate! })}>
              Move the target date to {pace.earliestDate}
            </button>
          ) : (
            <p>No target date that can be set is late enough.</p>
          )}
          {pace.goalsThatFit.length > 0 ? (
            <p>
              Or aim for less first. Each of these goals would fit on its own:{' '}
              {pace.goalsThatFit.map((key) => titles.get(key)).join(', ')}
            </p>
          ) : (
            <p>No required goal would fit on its own.</p>
          )}
        </div>
      )}
      {pace.schedule.length > 0 && (
        <details>
          <summary>When each step would be finished</summary>
          <ol>
            {pace.schedule.map((step) => (
              <li key={step.nodeKey}>
                {titles.get(step.nodeKey)}: {step.finishDate}
              </li>
            ))}
          </ol>
        </details>
      )}
      <form onSubmit={save} aria-label="Change the schedule">
        <NumberField
          label="Minutes a day for this quest"
          value={minutes ?? detail.dailyMinutes}
          min={1}
          max={1440}
          onChange={setMinutes}
        />
        <label>
          Target date (empty for none)
          <input type="date" value={date ?? targetDate ?? ''} onChange={(e) => setDate(e.target.value)} />
        </label>
        {error && <p role="alert">{error}</p>}
        <button type="submit" aria-disabled={busy}>
          Save the schedule
        </button>
        <button type="button" aria-disabled={busy} onClick={onAbandon}>
          Abandon this quest
        </button>
      </form>
    </section>
  )
}
