/** jsdom has no workers. This one answers on the spot, with what the real worker would answer. */

import { answer } from './editor/layout'

class InlineWorker {
  onmessage: ((event: { data: ReturnType<typeof answer> }) => void) | null = null
  onerror: (() => void) | null = null
  postMessage(asked: Parameters<typeof answer>[0]) {
    this.onmessage?.({ data: answer(asked) })
  }
  terminate() {}
}

// Assigned, not stubbed, so that a test's vi.unstubAllGlobals leaves it in place.
globalThis.Worker = InlineWorker as unknown as typeof Worker
