import { useInfiniteQuery, useQuery } from '@tanstack/react-query'
import { describe, requestAs, type Account, type DailyQueue, type EnrollmentList } from './api'
import { fetchMe, meKey } from './queries'
import { Link } from './router'

export function Dashboard({ me }: { me: Account }) {
  // XP changes as work is finished, so the account is read again once it has aged.
  useQuery({ queryKey: meKey, queryFn: ({ signal }) => fetchMe(signal), staleTime: 10_000 })

  return (
    <>
      <h2>Dashboard</h2>
      <p>
        Level {me.xp.level}, {me.xp.total} XP
      </p>
      <Today userId={me.id} />
      <Active userId={me.id} />
      <section aria-labelledby="start-heading">
        <h3 id="start-heading">Start something new</h3>
        <ul>
          <li>
            <Link href="/catalog">Choose a ready-made roadmap from the catalog</Link>
          </li>
          <li>
            <Link href="/roadmaps">Build your own roadmap by hand</Link>
          </li>
        </ul>
      </section>
    </>
  )
}

function Today({ userId }: { userId: string }) {
  const found = useQuery({
    queryKey: [userId, 'daily'],
    queryFn: ({ signal }) => requestAs<DailyQueue>(userId, 'GET', '/api/me/daily', undefined, signal),
  })
  const queue = found.data
  return (
    <section aria-labelledby="today-heading">
      <h3 id="today-heading">Today</h3>
      {found.isError && <p role="alert">{describe(found.error)}</p>}
      {!queue && !found.isError && <p>Loading today's queue…</p>}
      {queue && (
        <p>
          {queue.spentMinutes} of {queue.budgetMinutes} minutes used, {queue.remainingMinutes} left.
        </p>
      )}
      {queue?.emptyReason === 'NO_ELIGIBLE_WORK' && <p>There is no work waiting for you.</p>}
      {queue?.emptyReason === 'BUDGET_SPENT' && <p>Today's minutes are used up. Come back tomorrow.</p>}
      {queue && queue.items.length > 0 && (
        <ol>
          {queue.items.map((item) => (
            <li key={`${item.enrollmentId} ${item.nodeKey}`}>
              <Link href={`/enrollments/${item.enrollmentId}`}>{item.title}</Link> from {item.roadmapTitle},{' '}
              {item.minutes} minutes{item.partial && ' (part of it)'}
            </li>
          ))}
        </ol>
      )}
    </section>
  )
}

function Active({ userId }: { userId: string }) {
  // The list holds every status, newest first, so an old active one may be on a later page.
  const found = useInfiniteQuery({
    queryKey: [userId, 'enrollments'],
    queryFn: ({ pageParam, signal }) =>
      requestAs<EnrollmentList>(userId, 'GET', `/api/enrollments?page=${pageParam}`, undefined, signal),
    initialPageParam: 0,
    getNextPageParam: (last) => (last.hasMore ? last.page + 1 : undefined),
  })
  const active = found.data?.pages.flatMap((page) => page.enrollments).filter((each) => each.status === 'ACTIVE')
  return (
    <section aria-labelledby="active-heading">
      <h3 id="active-heading">Active quests</h3>
      {found.isError && <p role="alert">{describe(found.error)}</p>}
      {!active && !found.isError && <p>Loading your quests…</p>}
      {active && active.length === 0 && !found.hasNextPage && <p>You have no active quests yet.</p>}
      {active && active.length > 0 && (
        <ul>
          {active.map((each) => (
            <li key={each.id}>
              <Link href={`/enrollments/${each.id}`}>{each.title}</Link>
              {each.targetDate && `, target ${each.targetDate}`}
            </li>
          ))}
        </ul>
      )}
      {found.hasNextPage && (
        <button type="button" disabled={found.isFetchingNextPage} onClick={() => void found.fetchNextPage()}>
          Look for older quests
        </button>
      )}
    </section>
  )
}
