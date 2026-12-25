import { useEffect, useReducer, useRef, useState } from 'react'
import { ApiFailure, describe, request, type DraftSaved, type RoadmapDetail } from '../api'
import { fromVersion, reduce, toRequest } from './draft'
import { GraphCanvas } from './GraphCanvas'
import { NodeForm } from './NodeForm'
import { NodeList } from './NodeList'
import { ProblemList } from './ProblemList'
import { problemsOf } from './problems'

interface Props {
  id: string
  onSignedOut: () => void
}

export function RoadmapPage({ id, onSignedOut }: Props) {
  const [roadmap, setRoadmap] = useState<RoadmapDetail>()
  const [draft, dispatch] = useReducer(reduce, { nodes: [], edges: [] })
  const [loadError, setLoadError] = useState('')
  const [editing, setEditing] = useState(false)
  const [selected, setSelected] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)
  const [saveError, setSaveError] = useState('')
  const [saved, setSaved] = useState('')
  const newNodes = useRef(0)
  const addButton = useRef<HTMLButtonElement>(null)

  useEffect(() => {
    const controller = new AbortController()
    request<RoadmapDetail>('GET', `/api/roadmaps/${encodeURIComponent(id)}`, undefined, controller.signal)
      .then((found) => {
        dispatch({ type: 'load', draft: fromVersion(found.latestVersion) })
        setRoadmap(found)
      })
      .catch((failure) => {
        if (controller.signal.aborted) return
        if (failure instanceof ApiFailure && failure.status === 401) onSignedOut()
        else setLoadError(describe(failure))
      })
    return () => controller.abort()
  }, [id])

  if (loadError) return <p role="alert">{loadError}</p>
  if (!roadmap) return <p>Loading the roadmap…</p>

  const node = draft.nodes.find((each) => each.key === selected)

  function addNode() {
    const key = `new:${++newNodes.current}`
    dispatch({ type: 'addNode', key })
    setSelected(key)
  }

  function deleteNode(key: string) {
    dispatch({ type: 'removeNode', key })
    setSelected(null)
    addButton.current?.focus()
  }

  async function save(base: string | null) {
    setSaving(true)
    setSaveError('')
    setSaved('')
    try {
      const path = `/api/roadmaps/${encodeURIComponent(id)}/draft`
      const { version, assignedKeys } = await request<DraftSaved>('PUT', path, toRequest(base, draft))
      dispatch({ type: 'load', draft: fromVersion(version) })
      setRoadmap((old) => old && { ...old, latestVersionId: version.id, latestVersionNo: version.versionNo })
      setSelected((key) => (key === null ? null : (assignedKeys[key] ?? key)))
      setSaved(`Saved as version ${version.versionNo}.`)
    } catch (failure) {
      // The draft is untouched, so nothing typed is lost.
      setSaveError(describe(failure))
    } finally {
      setSaving(false)
    }
  }

  return (
    <>
      <h2>{roadmap.title}</h2>
      {roadmap.goalText && <p className="description">{roadmap.goalText}</p>}
      {roadmap.editable && (
        <button type="button" aria-pressed={editing} onClick={() => setEditing(!editing)}>
          Edit mode: {editing ? 'on' : 'off'}
        </button>
      )}
      {!editing && (
        <>
          <GraphCanvas draft={draft} />
          <NodeList draft={draft} />
        </>
      )}
      {editing && (
        // Nothing changes while a save is on its way, so its answer cannot overwrite newer typing.
        <fieldset className="editor" disabled={saving}>
          <button type="button" onClick={() => save(roadmap.latestVersionId)}>
            {saving ? 'Saving…' : 'Save'}
          </button>
          <span>Each save becomes the latest version of this roadmap.</span>
          {saved && <p aria-live="polite">{saved}</p>}
          {saveError && <p role="alert">Not saved. {saveError}</p>}
          <ProblemList draft={draft} problems={problemsOf(draft)} />
          <GraphCanvas
            draft={draft}
            onLink={saving ? undefined : (from, to) => dispatch({ type: 'addEdge', from, to })}
            onUnlink={saving ? undefined : (from, to) => dispatch({ type: 'removeEdge', from, to })}
          />
          <button type="button" ref={addButton} onClick={addNode}>
            Add node
          </button>
          <NodeList draft={draft} onSelect={setSelected} selected={selected} />
          {node && (
            <NodeForm
              key={node.key}
              draft={draft}
              node={node}
              dispatch={dispatch}
              onDelete={() => deleteNode(node.key)}
            />
          )}
        </fieldset>
      )}
    </>
  )
}
