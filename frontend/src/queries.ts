import { MutationCache, QueryCache, QueryClient } from '@tanstack/react-query'
import { ApiFailure, request, type Account } from './api'

/**
 * What the server holds, cached (project plan, section 12). The session is under `['me']`; every other key starts with
 * the ID of the account it was read for, so one account is never shown another's answers.
 */
export function createQueryClient(onUnauthorized: (client: QueryClient) => void): QueryClient {
  const failed = (failure: unknown) => {
    if (failure instanceof ApiFailure && failure.status === 401) onUnauthorized(client)
  }
  const client: QueryClient = new QueryClient({
    queryCache: new QueryCache({ onError: failed }),
    mutationCache: new MutationCache({ onError: failed }),
    defaultOptions: {
      queries: {
        // A refusal stays a refusal; only a server that could not answer is worth asking again.
        retry: (failures, error) =>
          failures < 1 && !(error instanceof ApiFailure && error.status >= 400 && error.status < 500),
        retryDelay: 300,
        // Otherwise a browser that says it is offline leaves a page loading for ever.
        networkMode: 'always',
      },
      mutations: { networkMode: 'always' },
    },
  })
  return client
}

export const meKey = ['me'] as const

/** The signed-in account, or null if nobody is signed in. */
export async function fetchMe(signal?: AbortSignal): Promise<Account | null> {
  let answer: Account | undefined
  try {
    answer = await request<Account | undefined>('GET', '/api/me', undefined, signal)
  } catch (failure) {
    if (failure instanceof ApiFailure && failure.status === 401) return null
    throw failure
  }
  if (typeof answer?.username !== 'string') {
    throw new ApiFailure(200, 'UNREADABLE', 'The server gave an answer that could not be read. Reload to try again.')
  }
  return answer
}

/** Drops everything read for any account but the one given. */
export function forgetOthers(client: QueryClient, keep?: string) {
  client.removeQueries({ predicate: (query) => query.queryKey[0] !== 'me' && query.queryKey[0] !== keep })
  client.getMutationCache().clear()
}

/**
 * Writes who is signed in. A read of it that is still running was asked before this was known, and its answer would undo
 * the write, so it is stopped first.
 */
export async function setMe(client: QueryClient, who: Account | null) {
  await client.cancelQueries({ queryKey: meKey })
  client.setQueryData(meKey, who)
}

export async function signedOut(client: QueryClient) {
  forgetOthers(client)
  await setMe(client, null)
}
