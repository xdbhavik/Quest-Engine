/** Places a graph off the page's thread (§12). */

import { answer } from '../editor/layout'

self.onmessage = (event: MessageEvent<Parameters<typeof answer>[0]>) => self.postMessage(answer(event.data))
