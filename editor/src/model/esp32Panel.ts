/** How it goes with an ESP32 panel, in the add-on's words. */
export type Esp32PanelState =
  | 'starting'
  | 'offline'
  | 'not_a_panel'
  | 'needs_update'
  | 'too_new'
  | 'unpaired'
  | 'paired_elsewhere'
  | 'no_touch'
  | 'waiting_for_code'
  | 'wrong_code'
  | 'waiting_for_tap'
  | 'wait'
  | 'pairing_failed'
  | 'connected'

export interface Esp32PanelStatus {
  deviceId: string
  name: string
  address: string
  state: Esp32PanelState
  /** Seconds until the panel takes a next attempt, while the state is `wait`. */
  waitSeconds: number
  /** Whether it was paired once. It can be offline all the same. */
  paired: boolean
}

const MESSAGES: Record<Exclude<Esp32PanelState, 'wait'>, string> = {
  starting: 'Looking for the panel…',
  offline: 'Nothing answers at this address. Check that the panel is on and on the same network.',
  not_a_panel: 'Something else answers at this address. Check the address on the panel.',
  needs_update: 'This panel needs an update. Install the current firmware on it, then pair it.',
  too_new: "This panel's firmware is newer than this add-on. Update the add-on.",
  unpaired: 'Not paired yet.',
  paired_elsewhere:
    'This panel is paired with another server, or its key was removed here. Hold the panel for ten seconds, let go, and tap it to reset it. Then pair it again.',
  no_touch: 'This panel has no touchscreen, so it cannot be paired yet.',
  waiting_for_code: 'Type the six digits that the panel shows.',
  wrong_code: 'That code is not right. Ask for a new one.',
  waiting_for_tap: 'The code is right. Now tap the panel to finish.',
  pairing_failed: 'Pairing did not finish. Ask for a new code.',
  connected: 'Connected.',
}

export function panelMessage(panel: Pick<Esp32PanelStatus, 'state' | 'waitSeconds'>): string {
  if (panel.state !== 'wait') return MESSAGES[panel.state]
  const seconds = Math.max(1, panel.waitSeconds)
  return `Too many tries. The panel takes a new one in ${seconds} ${seconds === 1 ? 'second' : 'seconds'}.`
}

/** Whether asking for a new code can help now. */
export function canAskForCode(panel: Pick<Esp32PanelStatus, 'state'>): boolean {
  return ['unpaired', 'wrong_code', 'pairing_failed', 'wait'].includes(panel.state)
}

/** The digits of what somebody typed: people put a space or a dash in the middle. */
export function codeDigits(typed: string): string {
  return typed.replace(/\D/g, '').slice(0, 6)
}
