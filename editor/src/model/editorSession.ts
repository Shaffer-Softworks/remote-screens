// What one design hands the other when you switch with a screen open. The screen and its unsaved edits are in the
// store already; this is the rest of the session, which would otherwise start over.

import type { History } from './history'
import type { Screen } from './types'

export interface EditorSession {
  screenId: string
  pageId: string
  previewDark: boolean
  deviceKey: string
  past: History<Screen>
}

let carried: EditorSession | undefined

export function carrySession(session: EditorSession): void {
  carried = session
}

/** The session carried for [screenId], once; one carried for another screen is dropped. */
export function takeSession(screenId: string): EditorSession | undefined {
  const session = carried
  carried = undefined
  return session?.screenId === screenId ? session : undefined
}
