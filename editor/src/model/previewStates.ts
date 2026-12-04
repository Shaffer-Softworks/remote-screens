// "Preview as" in the editor: every entity on the canvas shown on, off or unavailable, to check a screen's colours
// and rules without touching the real devices. Only the canvas reads it; the entity library keeps the live states.

import type { EntityInfo } from './types'

export type PreviewStates = 'live' | 'on' | 'off' | 'unavailable'

export const PREVIEW_STATES: { value: PreviewStates; label: string }[] = [
  { value: 'live', label: 'Live states' },
  { value: 'on', label: 'All on' },
  { value: 'off', label: 'All off' },
  { value: 'unavailable', label: 'All unavailable' },
]

/** What "on" and "off" are called in each domain that is not simply on or off. */
const ON_OFF: Record<string, [on: string, off: string]> = {
  cover: ['open', 'closed'],
  lock: ['unlocked', 'locked'],
  climate: ['heat', 'off'],
  water_heater: ['eco', 'off'],
  media_player: ['playing', 'off'],
  vacuum: ['cleaning', 'docked'],
  person: ['home', 'not_home'],
  device_tracker: ['home', 'not_home'],
  alarm_control_panel: ['armed_away', 'disarmed'],
  valve: ['open', 'closed'],
  lawn_mower: ['mowing', 'docked'],
}

/** Domains with an on and an off. Sensors and the like keep their value when previewed on or off. */
const TWO_STATE = new Set([
  'light',
  'switch',
  'fan',
  'input_boolean',
  'binary_sensor',
  'humidifier',
  'siren',
  'remote',
  'automation',
  'script',
  ...Object.keys(ON_OFF),
])

/** [entity] as the canvas shows it while previewing [mode]. */
export function previewEntity(entity: EntityInfo, mode: PreviewStates): EntityInfo {
  if (mode === 'live') return entity
  if (mode === 'unavailable') return { ...entity, state: 'unavailable' }
  if (!TWO_STATE.has(entity.domain)) return entity
  const [on, off] = ON_OFF[entity.domain] ?? ['on', 'off']
  return { ...entity, state: mode === 'on' ? on : off }
}
