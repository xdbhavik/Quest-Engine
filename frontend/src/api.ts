/** The calls to the server. Every change sends the session cookie and the CSRF header (decision 0011). */

export interface Me {
  id: string
  username: string
}

/** What `GET /api/me` answers. */
export interface Account extends Me {
  email: string
  role: string
  timezone: string
  dailyBudgetMinutes: number
  xp: { total: number; level: number }
  /** The policy in force and whether this account has accepted it. Left out while there is none. */
  policy?: { version: number; accepted: boolean }
}

/** The privacy policy and terms in force, as plain text. */
export interface Policy {
  version: number
  text: string
}

export interface RoadmapSummary {
  id: string
  title: string
  goalText: string | null
  visibility: string
  latestVersionId: string | null
  latestVersionNo: number | null
  createdAt: string
  updatedAt: string
}

export interface RoadmapList {
  roadmaps: RoadmapSummary[]
  page: number
  hasMore: boolean
}

export interface ChecklistView {
  key: string
  label: string
  estimatedMinutes: number
}

export interface ResourceView {
  kind: 'DOC' | 'VIDEO' | 'PRACTICE'
  url: string
  title: string
  cost: 'FREE' | 'PAID'
  language: string
  level: 'BEGINNER' | 'INTERMEDIATE' | 'ADVANCED' | null
}

export interface NodeView {
  key: string
  title: string
  description: string | null
  tier: number
  estimatedMinutes: number
  requiredGoal: boolean
  position: { x: number; y: number } | null
  checklist: ChecklistView[]
  resources: ResourceView[]
}

export interface VersionView {
  id: string
  versionNo: number
  nodes: NodeView[]
  edges: { from: string; to: string }[]
}

export interface DraftSaved {
  version: VersionView
  assignedKeys: Record<string, string>
}

export interface RoadmapDetail extends RoadmapSummary {
  editable: boolean
  latestVersion: VersionView | null
  /** The questions of the latest version (decision C3). */
  placement: PlacementQuestion[]
}

export type StartingLevel = 'BEGINNER' | 'INTERMEDIATE' | 'ADVANCED'

export interface PlacementQuestion {
  nodeKey: string
  from: StartingLevel
  question: string
}

/** A refused or failed call. Status 0 means the server gave no answer. */
export class ApiFailure extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    message: string,
    readonly details: Record<string, unknown> = {},
  ) {
    super(message)
  }
}

const UNAVAILABLE = 'The server is unavailable. Check your connection and try again.'

function csrfToken(): string | undefined {
  // Read again for every change, because signing in and out replaces the token.
  return document.cookie
    .split('; ')
    .find((pair) => pair.startsWith('XSRF-TOKEN='))
    ?.slice('XSRF-TOKEN='.length)
}

async function send(path: string, init: RequestInit): Promise<Response> {
  try {
    return await fetch(path, { credentials: 'same-origin', ...init })
  } catch (error) {
    if (init.signal?.aborted) throw error
    throw new ApiFailure(0, 'UNAVAILABLE', UNAVAILABLE)
  }
}

/** The paths that say who is signed in, or change it. Every other call names the account it is made for. */
export type OpenPath = '/api/me' | `/api/auth/${string}`

type AccountListener = (was: string) => void

const accountListeners = new Set<AccountListener>()

/** Told when the server refuses a call because it was made for an account that is no longer the signed-in one. */
export function onAccountChanged(listener: AccountListener): () => void {
  accountListeners.add(listener)
  return () => accountListeners.delete(listener)
}

export function request<T>(method: string, path: OpenPath, body?: unknown, signal?: AbortSignal): Promise<T> {
  return call<T>(undefined, method, path, body, signal)
}

/**
 * A call for what one account sees or does. The server answers it only while that account is signed in, so another's
 * answer never reaches the cache or the screen.
 */
export function requestAs<T>(
  accountId: string,
  method: string,
  path: string,
  body?: unknown,
  signal?: AbortSignal,
): Promise<T> {
  return call<T>(accountId, method, path, body, signal)
}

async function call<T>(
  accountId: string | undefined,
  method: string,
  path: string,
  body?: unknown,
  signal?: AbortSignal,
): Promise<T> {
  const headers: Record<string, string> = {}
  if (accountId !== undefined) headers['X-Account-Id'] = accountId
  if (method !== 'GET') {
    // Any answer sets the cookie, even a refusal.
    if (!csrfToken()) await send('/api/me', { method: 'GET' })
    headers['X-XSRF-TOKEN'] = csrfToken() ?? ''
  }
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  const response = await send(path, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
    signal,
  })

  const text = await response.text()
  let answer: unknown
  try {
    answer = text === '' ? undefined : JSON.parse(text)
  } catch {
    throw new ApiFailure(response.status, 'UNAVAILABLE', UNAVAILABLE)
  }
  if (response.ok) return answer as T

  const error = (answer ?? {}) as { code?: string; message?: string; details?: Record<string, unknown> }
  if (error.code === 'ACCOUNT_CHANGED' && accountId !== undefined) {
    accountListeners.forEach((listener) => listener(accountId))
  }
  if (response.status === 429) {
    throw new ApiFailure(429, 'TOO_MANY_REQUESTS', 'Too many attempts. Wait a few minutes, then try again.')
  }
  throw new ApiFailure(response.status, error.code ?? 'UNAVAILABLE', error.message ?? UNAVAILABLE, error.details)
}

/** What to tell the user, with the fields the server named. */
export function describe(failure: unknown): string {
  if (!(failure instanceof ApiFailure)) return 'Something went wrong. Try again.'
  const fields = failure.details.fields
  if (!Array.isArray(fields)) return failure.message
  const named = (fields as { field: string; message: string }[]).map((f) => `${f.field} ${f.message}`)
  return `${failure.message} ${named.join('; ')}`
}

export interface Enrollment {
  id: string
  roadmapId: string
  versionId: string
  status: 'ACTIVE' | 'PAUSED' | 'COMPLETED' | 'ABANDONED'
  startedAt: string
  targetDate: string | null
  dailyMinutes: number
  title: string
}

export interface EnrollmentList {
  enrollments: Enrollment[]
  page: number
  hasMore: boolean
}

export interface QueueItem {
  enrollmentId: string
  roadmapTitle: string
  nodeKey: string
  title: string
  state: 'AVAILABLE' | 'IN_PROGRESS'
  prerequisiteReopened: boolean
  remainingMinutes: number
  minutes: number
  partial: boolean
}

export interface DailyQueue {
  date: string
  budgetMinutes: number
  spentMinutes: number
  remainingMinutes: number
  items: QueueItem[]
  emptyReason: 'NO_ELIGIBLE_WORK' | 'BUDGET_SPENT' | 'NOT_IN_TODAYS_QUEUE' | null
}

export interface CatalogEntry {
  goal: string
  aliases: string[]
  roadmapId: string
  title: string
  summary: string
  versionNo: number
  nodeCount: number
  estimatedMinutes: number
}

export type NodeState = 'LOCKED' | 'AVAILABLE' | 'IN_PROGRESS' | 'COMPLETED' | 'CREDITED'

export interface QuestNode {
  key: string
  title: string
  description: string | null
  tier: number
  estimatedMinutes: number
  requiredGoal: boolean
  xpValue: number
  state: NodeState
  prerequisiteReopened: boolean
  checklist: (ChecklistView & { done: boolean })[]
  resourceFit: 'FITS' | 'NONE_FIT' | 'NONE_LISTED'
  resources: ResourceView[]
}

export interface EnrollmentDetail extends Enrollment {
  versionNo: number
  nodes: QuestNode[]
  edges: { from: string; to: string }[]
  criticalPath: string[]
  pace: Pace
}

/** How the work left spreads over the learner's days, worked out when the enrollment is read. */
export interface Pace {
  /** The lower of the enrollment's and the account's minutes a day. */
  dailyMinutes: number
  requiredMinutes: number
  availableMinutes: number | null
  shortfallMinutes: number
  finishDate: string
  /** Given with a shortfall, if a target date that late may be set. */
  earliestDate: string | null
  goalsThatFit: string[]
  schedule: { nodeKey: string; finishDate: string }[]
}
