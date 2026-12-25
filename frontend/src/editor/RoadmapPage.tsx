import { useEffect, useState } from 'react'
import { ApiFailure, describe, request, type RoadmapDetail } from '../api'
import { fromVersion } from './draft'
import { GraphCanvas } from './GraphCanvas'
import { NodeList } from './NodeList'
import { ProblemList } from './ProblemList'
import { problemsOf } from './problems'

interface Props {
  id: string
  onSignedOut: () => void
}

export function RoadmapPage({ id, onSignedOut }: Props) {
  const [roadmap, setRoadmap] = useState<RoadmapDetail>()
  const [error, setError] = useState('')
  const [editing, setEditing] = useState(false)

  useEffect(() => {
    const controller = new AbortController()
    request<RoadmapDetail>('GET', `/api/roadmaps/${encodeURIComponent(id)}`, undefined, controller.signal)
      .then(setRoadmap)
      .catch((failure) => {
        if (controller.signal.aborted) return
        if (failure instanceof ApiFailure && failure.status === 401) onSignedOut()
        else setError(describe(failure))
      })
    return () => controller.abort()
  }, [id])

  if (error) return <p role="alert">{error}</p>
  if (!roadmap) return <p>Loading the roadmap…</p>

  const draft = fromVersion(roadmap.latestVersion)
  return (
    <>
      <h2>{roadmap.title}</h2>
      {roadmap.goalText && <p className="description">{roadmap.goalText}</p>}
      {roadmap.editable && (
        <button type="button" aria-pressed={editing} onClick={() => setEditing(!editing)}>
          Edit mode: {editing ? 'on' : 'off'}
        </button>
      )}
      {editing && <ProblemList draft={draft} problems={problemsOf(draft)} />}
      <GraphCanvas draft={draft} />
      <NodeList draft={draft} />
    </>
  )
}
