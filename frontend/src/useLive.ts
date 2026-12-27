import { useCallback, useEffect, useRef } from 'react'

/**
 * Says whether this part of the page is still shown. A page is keyed by the account and the path, and signing out takes
 * it down, so a call that outlived it began in another session or somewhere the user has left, and its answer must not
 * change who is signed in or where they are.
 */
export function useLive(): () => boolean {
  const live = useRef(true)
  useEffect(() => {
    live.current = true
    return () => {
      live.current = false
    }
  }, [])
  return useCallback(() => live.current, [])
}
