import { useEffect, useReducer, useRef, useState } from 'react'
import { ApiFailure, describe, request, requestAs, type DraftSaved, type Me, type RoadmapDetail } from '../api'
import { SignIn } from '../SignIn'
import { fromVersion, rebase, reduce, sameGraph, toRequest, type Draft } from './draft'
import { GraphCanvas } from './GraphCanvas'
import { NodeForm } from './NodeForm'
import { NodeList } from './NodeList'
import { ProblemItems, ProblemList, WarningIcon } from './ProblemList'
import { problemsOf, serverProblems, type Problem } from './problems'

interface Props {
  id: string
  /** Who opened it. Only they may continue the draft after their session ends. */
  me: Me
  onSignedOut: () => void
  /** Told whether leaving now would lose changes. */
  onUnsaved?: (unsaved: boolean) => void
}

export function RoadmapPage({ id, me, onSignedOut, onUnsaved }: Props) {
  const [roadmap, setRoadmap] = useState<RoadmapDetail>()
  const [draft, dispatch] = useReducer(reduce, { nodes: [], edges: [] })
  const [loadError, setLoadError] = useState('')
  const [editing, setEditing] = useState(false)
  const [selected, setSelected] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)
  const [saveError, setSaveError] = useState('')
  const [saved, setSaved] = useState('')
  /** Why the server refused the last save, node by node. */
  const [refused, setRefused] = useState<Problem[]>([])
  /** Set when someone else saved first. The number is that of their version. */
  const [conflict, setConflict] = useState<{ versionNo?: number } | null>(null)
  /** Why signing in again is needed, or null if it is not. */
  const [signedOut, setSignedOut] = useState<'ended' | 'switched' | null>(null)
  /** The graph as the server has it, to tell whether there is anything to lose. */
  const [stored, setStored] = useState<Draft>({ nodes: [], edges: [] })
  const newNodes = useRef(0)
  const addButton = useRef<HTMLButtonElement>(null)

  useEffect(() => {
    const controller = new AbortController()
    requestAs<RoadmapDetail>(me.id, 'GET', `/api/roadmaps/${encodeURIComponent(id)}`, undefined, controller.signal)
      .then((found) => {
        show(fromVersion(found.latestVersion))
        setRoadmap(found)
      })
      .catch((failure) => {
        if (controller.signal.aborted) return
        if (failure instanceof ApiFailure && failure.status === 401) onSignedOut()
        else setLoadError(describe(failure))
      })
    return () => controller.abort()
  }, [id])

  const unsaved = !sameGraph(draft, stored)

  // Links and closing the tab are the ways out of this page, and the browser asks before either.
  useEffect(() => {
    onUnsaved?.(unsaved)
    if (!unsaved) return
    const warn = (event: BeforeUnloadEvent) => event.preventDefault()
    window.addEventListener('beforeunload', warn)
    return () => {
      window.removeEventListener('beforeunload', warn)
      onUnsaved?.(false)
    }
  }, [unsaved])

  /** Puts a graph the server holds into the editor. */
  function show(found: Draft) {
    dispatch({ type: 'load', draft: found })
    setStored(found)
  }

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

  const path = `/api/roadmaps/${encodeURIComponent(id)}`

  function starting() {
    setSaving(true)
    setSaveError('')
    setSaved('')
    setRefused([])
  }

  /**
   * Asks for a sign-in if that is what the failure needs. The server refuses a call once another account has signed in.
   * A 404 may mean the same, because this roadmap is hidden from that account.
   */
  async function sessionLost(failure: ApiFailure): Promise<boolean> {
    let lost: 'ended' | 'switched' | null = failure.status === 401 ? 'ended' : null
    if (failure.code === 'ACCOUNT_CHANGED') lost = 'switched'
    if (failure.status === 404) {
      try {
        const who = await request<Me>('GET', '/api/me')
        if (who.id !== me.id) lost = 'switched'
      } catch (again) {
        if (again instanceof ApiFailure && again.status === 401) lost = 'ended'
      }
    }
    if (lost) setSignedOut(lost)
    return lost !== null
  }

  /** Whatever went wrong, the draft is untouched, so nothing typed is lost. */
  async function failed(failure: unknown, sent: Draft) {
    if (!(failure instanceof ApiFailure)) return setSaveError(describe(failure))
    if (await sessionLost(failure)) return
    if (failure.status === 409) return setConflict({ versionNo: failure.details.latestVersionNo as number })
    const problems = serverProblems(failure, sent)
    setRefused(problems)
    setSaveError(problems.length > 0 ? failure.message : describe(failure))
  }

  async function put(base: string | null, sent: Draft) {
    try {
      const { version, assignedKeys } = await requestAs<DraftSaved>(me.id, 'PUT', `${path}/draft`, toRequest(base, sent))
      show(fromVersion(version))
      setRoadmap((old) => old && { ...old, latestVersionId: version.id, latestVersionNo: version.versionNo })
      setSelected((key) => (key === null ? null : (assignedKeys[key] ?? key)))
      setConflict(null)
      setSignedOut(null)
      setSaved(`Saved as version ${version.versionNo}.`)
    } catch (failure) {
      await failed(failure, sent)
    }
  }

  async function save() {
    starting()
    await put(roadmap!.latestVersionId, draft)
    setSaving(false)
  }

  /** Saves the draft over the other version, after making its keys fit that one. */
  async function keepMine() {
    starting()
    try {
      const found = await requestAs<RoadmapDetail>(me.id, 'GET', path)
      // Only the version the notice named may be replaced, so a newer one has to be asked about.
      if (found.latestVersionNo !== conflict!.versionNo) {
        setConflict({ versionNo: found.latestVersionNo ?? undefined })
        setSaving(false)
        return
      }
      const mine = rebase(draft, found.latestVersion, () => `new:${++newNodes.current}`)
      dispatch({ type: 'load', draft: mine.draft })
      setRoadmap(found)
      setSelected((key) => (key === null ? null : (mine.renamed.get(key) ?? key)))
      setConflict(null)
      await put(found.latestVersionId, mine.draft)
    } catch (failure) {
      if (!(failure instanceof ApiFailure && (await sessionLost(failure)))) setSaveError(describe(failure))
    }
    setSaving(false)
  }

  async function loadTheirs() {
    if (!window.confirm('Discard your changes and load the other version?')) return
    starting()
    try {
      const found = await requestAs<RoadmapDetail>(me.id, 'GET', path)
      show(fromVersion(found.latestVersion))
      setRoadmap(found)
      setSelected(null)
      setConflict(null)
    } catch (failure) {
      if (!(failure instanceof ApiFailure && (await sessionLost(failure)))) setSaveError(describe(failure))
    }
    setSaving(false)
  }

  async function signedInAgain(who: Me) {
    if (who.id !== me.id) {
      let message = `That is a different account. Sign in as ${me.username} to keep these changes.`
      try {
        await request('POST', '/api/auth/logout')
      } catch (failure) {
        // A 401 means that account is already signed out.
        if (!(failure instanceof ApiFailure && failure.status === 401)) {
          message += ` Signing ${who.username} out failed, so that account is still signed in on this browser.`
        }
      }
      throw new ApiFailure(403, 'OTHER_ACCOUNT', message)
    }
    setSignedOut(null)
    setSaved('Signed in again. Your changes are not saved yet.')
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
      {signedOut && (
        // Over the editor, which stays as it is. Signing in is a form of its own, so it sits outside the fieldset.
        <>
          <p role="alert">
            {signedOut === 'ended' ? 'Your session ended' : 'Another account signed in on this browser'}, so nothing was
            saved. Your changes are still here. Sign in{signedOut === 'switched' && ` as ${me.username}`} to save them.
          </p>
          <SignIn onSignedIn={signedInAgain} />
        </>
      )}
      {editing && (
        // Nothing changes while a save is on its way, so its answer cannot overwrite newer typing.
        <fieldset className="editor" disabled={saving}>
          <button type="button" onClick={save}>
            {saving ? 'Saving…' : 'Save'}
          </button>
          <span>Each save becomes the latest version of this roadmap.</span>
          {saved && <p aria-live="polite">{saved}</p>}
          {saveError && <p role="alert">Not saved. {saveError}</p>}
          {refused.length > 0 && (
            <section aria-labelledby="refused-heading">
              <h3 id="refused-heading">Refused by the server: {refused.length}</h3>
              <ProblemItems draft={draft} problems={refused} />
            </section>
          )}
          {conflict && (
            <section aria-labelledby="conflict-heading">
              <h3 id="conflict-heading">
                <WarningIcon />
                Not saved: this roadmap was changed somewhere else
              </h3>
              <p role="alert">
                {conflict.versionNo ? `It is now at version ${conflict.versionNo}. ` : ''}Your changes are still here.
                Keeping yours replaces the other changes, and they cannot be brought back here.
              </p>
              <button type="button" onClick={keepMine}>
                Keep mine
              </button>
              <button type="button" onClick={loadTheirs}>
                Load theirs
              </button>
            </section>
          )}
          <ProblemList draft={draft} problems={problemsOf(draft)} />
          <GraphCanvas
            draft={draft}
            refused={refused}
            onLink={saving ? undefined : (from, to) => dispatch({ type: 'addEdge', from, to })}
            onUnlink={saving ? undefined : (from, to) => dispatch({ type: 'removeEdge', from, to })}
          />
          <button type="button" ref={addButton} onClick={addNode}>
            Add node
          </button>
          <NodeList draft={draft} onSelect={setSelected} selected={selected} refused={refused} />
          {node && (
            <NodeForm
              key={node.key}
              draft={draft}
              node={node}
              refused={refused}
              dispatch={dispatch}
              onDelete={() => deleteNode(node.key)}
            />
          )}
        </fieldset>
      )}
    </>
  )
}
