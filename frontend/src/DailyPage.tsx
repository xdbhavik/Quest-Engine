import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { describe, requestAs, type DailyQueue, type EnrollmentList } from './api'
import { emptyMessages } from './queueText'
import { Link } from './router'

/** What fits in today's minutes (§6.3), for every quest or for one of them. */
export function DailyPage({ userId }: { userId: string }) {
  // Empty for every quest.
  const [only, setOnly] = useState('')
  const found = useQuery({
    queryKey: [userId, 'daily', only],
    queryFn: ({ signal }) => {
      const path = only ? `/api/enrollments/${encodeURIComponent(only)}/daily` : '/api/me/daily'
      return requestAs<DailyQueue>(userId, 'GET', path, undefined, signal)
    },
  })
  // The newest page of quests is offered to choose from. The queue itself covers every active one.
  const quests = useQuery({
    queryKey: [userId, 'enrollments', 'newest'],
    queryFn: ({ signal }) => requestAs<EnrollmentList>(userId, 'GET', '/api/enrollments?page=0', undefined, signal),
  })
  const active = quests.data?.enrollments.filter((each) => each.status === 'ACTIVE') ?? []
  const queue = found.data

  return (
    <>
      <h2>Daily quest</h2>
      {active.length > 1 && (
        <label>
          Show
          <select value={only} onChange={(e) => setOnly(e.target.value)}>
            <option value="">All quests</option>
            {active.map((each) => (
              <option key={each.id} value={each.id}>
                {each.title}
              </option>
            ))}
          </select>
        </label>
      )}
      {found.isError && <p role="alert">{describe(found.error)}</p>}
      {!queue && !found.isError && <p>Loading today's queue…</p>}
      {queue && <Queue queue={queue} />}
    </>
  )
}

function Queue({ queue }: { queue: DailyQueue }) {
  return (
    <>
      <p>
        {queue.spentMinutes} of {queue.budgetMinutes} minutes used, {queue.remainingMinutes} left.
      </p>
      {/* More than the budget can be spent, and the bar stops at full. */}
      <progress
        aria-label="Minutes used today"
        max={queue.budgetMinutes}
        value={Math.min(queue.spentMinutes, queue.budgetMinutes)}
      />
      {queue.emptyReason && <p>{emptyMessages[queue.emptyReason]}</p>}
      {queue.items.length > 0 && (
        <ol aria-label="Today's sessions">
          {queue.items.map((item) => (
            <li key={`${item.enrollmentId} ${item.nodeKey}`}>
              <Link href={`/enrollments/${item.enrollmentId}`}>{item.title}</Link> from {item.roadmapTitle},{' '}
              {item.minutes} minutes
              {item.state === 'IN_PROGRESS' && ', in progress'}
              {item.prerequisiteReopened && ', a step it needs was reopened'}
              {item.partial && (
                <>
                  <p>
                    Part of it: {item.minutes} of the {item.remainingMinutes} minutes left in this step.
                  </p>
                  <p className="mark">
                    Tick items as you finish them. With nothing ticked, no budget is used and this will be offered again.
                  </p>
                </>
              )}
            </li>
          ))}
        </ol>
      )}
    </>
  )
}
