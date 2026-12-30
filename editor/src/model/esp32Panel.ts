import type { PlayerStatus, Screen } from './types'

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
  /** How far the page is turned to the right on the glass, one of `ROTATIONS`. Absent from an older add-on. */
  rotation?: number
  /** The panel's own size in pixels, whichever way the page is turned; 0 until it has connected. */
  width?: number
  height?: number
  /** Whether its taps are corrected. Absent from an older add-on, which cannot calibrate. */
  calibrated?: boolean
  /** How the last calibration went, or nothing when there was none lately. */
  calibration?: 'running' | 'done' | 'failed' | 'stopped' | null
}

/** A panel that says on the network that it is there. It does not say whether it is paired. */
export interface FoundEsp32Panel {
  name: string
  address: string
  board: string
}

/** The [found] panels that are not in the list of [added] ones. People add one by its number or by its name. */
export function panelsToAdd(
  found: FoundEsp32Panel[],
  added: Pick<Esp32PanelStatus, 'address'>[],
): FoundEsp32Panel[] {
  const hosts = new Set(added.map(panel => panel.address.toLowerCase().replace(/:\d+$/, '')))
  return found.filter(panel => {
    const name = panel.name.toLowerCase()
    return ![panel.address, name, `${name}.local`].some(host => hosts.has(host))
  })
}

/** In degrees. */
export const ROTATIONS = [0, 90, 180, 270]

/** What a page turned by [degrees] looks like on the panel. A square one, or one never seen, has only the degrees. */
export function rotationName(degrees: number, panel: Pick<Esp32PanelStatus, 'width' | 'height'>): string {
  const { width = 0, height = 0 } = panel
  if (width === height) return `${degrees}°`
  const isWide = width > height !== (degrees % 180 !== 0)
  const shape = isWide ? 'Landscape' : 'Portrait'
  const side = degrees === 180 ? ', upside down' : degrees === 270 ? ', other way' : ''
  return `${shape}${side} (${degrees}°)`
}

/** Whether [screen] was designed for a page of the other shape than the panel [player] shows. */
export function hasOtherShape(
  player: Pick<PlayerStatus, 'widthDp' | 'heightDp'> | undefined,
  screen: Pick<Screen, 'designSize'> | undefined,
): boolean {
  const design = screen?.designSize
  if (!player || !design) return false
  const wide = (width: number, height: number) => Math.sign(width - height)
  return (
    wide(player.widthDp, player.heightDp) * wide(design.widthDp, design.heightDp) < 0
  )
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

const CALIBRATION_MESSAGES = {
  running: 'Tap each cross on the panel, right in the middle. Without a tap for a minute, your page comes back.',
  done: 'Touch is calibrated.',
  failed: 'The taps did not match the crosses, so nothing has changed. Try again.',
  stopped: 'Calibration stopped. Nothing has changed.',
}

/** What to say about calibrating [panel], or nothing. */
export function calibrationMessage(panel: Pick<Esp32PanelStatus, 'calibration'>): string {
  return panel.calibration ? CALIBRATION_MESSAGES[panel.calibration] : ''
}

/** Which buttons for its touch [panel] gets. Without a connection it can show no crosses, but the reset still works. */
export function calibrationButtons(
  panel: Pick<Esp32PanelStatus, 'state' | 'calibrated' | 'calibration'>,
): ('calibrate' | 'stop' | 'reset')[] {
  if (panel.calibrated === undefined) return []
  if (panel.calibration === 'running') return ['stop']
  return [
    ...(panel.state === 'connected' ? (['calibrate'] as const) : []),
    ...(panel.calibrated ? (['reset'] as const) : []),
  ]
}

/** Whether asking for a new code can help now. */
export function canAskForCode(panel: Pick<Esp32PanelStatus, 'state'>): boolean {
  return ['unpaired', 'wrong_code', 'pairing_failed', 'wait'].includes(panel.state)
}

/** The digits of what somebody typed: people put a space or a dash in the middle. */
export function codeDigits(typed: string): string {
  return typed.replace(/\D/g, '').slice(0, 6)
}
