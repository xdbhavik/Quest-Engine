import { useQuery } from '@tanstack/react-query'
import { describe, requestAs, type CatalogEntry } from './api'
import { Link } from './router'

/** The curated roadmaps (decision C9). */
export function Catalog({ userId }: { userId: string }) {
  const found = useQuery({
    queryKey: [userId, 'catalog'],
    queryFn: ({ signal }) => requestAs<{ entries: CatalogEntry[] }>(userId, 'GET', '/api/catalog', undefined, signal),
  })
  const entries = found.data?.entries
  return (
    <>
      <h2>Catalog</h2>
      {found.isError && <p role="alert">{describe(found.error)}</p>}
      {!entries && !found.isError && <p>Loading the catalog…</p>}
      {entries && entries.length === 0 && (
        <p>
          There are no ready-made roadmaps yet. You can <Link href="/roadmaps">build your own</Link>.
        </p>
      )}
      {entries && entries.length > 0 && (
        <ul>
          {entries.map((entry) => (
            <li key={entry.roadmapId}>
              <h3>{entry.title}</h3>
              <p className="description">{entry.summary}</p>
              <p>
                {entry.nodeCount} steps, about {entry.estimatedMinutes} minutes in all. Goal: {entry.goal}
                {entry.aliases.length > 0 && ` (also: ${entry.aliases.join(', ')})`}
              </p>
              <p>
                <Link href={`/roadmaps/${entry.roadmapId}`}>Look at {entry.title}</Link>{' '}
                <Link href={`/roadmaps/${entry.roadmapId}/enroll`}>Start {entry.title}</Link>
              </p>
            </li>
          ))}
        </ul>
      )}
    </>
  )
}
