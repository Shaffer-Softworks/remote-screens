// What the Stage design works out for itself: which pages fit side by side, and the tablet being dragged.

import { shallowRef } from 'vue'
import type { PlayerStatus } from './types'

export type StageTab = 'add' | 'selected' | 'page' | 'screen' | 'tablets'

/** The paired tablet being dragged onto a screen. Kept apart from `dragged`, which is about what goes on a page. */
export const draggedTablet = shallowRef<PlayerStatus | null>(null)

/** How many devices of [device]'s shape fit side by side in [room] at its full height: at least one. */
export function pagesThatFit(
  room: { w: number; h: number },
  device: { w: number; h: number },
  gap: number,
): number {
  if (room.w <= 0 || room.h <= 0 || device.h <= 0) return 1
  const width = (room.h * device.w) / device.h
  return Math.max(1, Math.floor((room.w + gap) / (width + gap)))
}

/** The indexes shown beside each other when [fits] of [count] pages do: a run that holds [active]. */
export function pageWindow(count: number, active: number, fits: number): number[] {
  const size = Math.min(Math.max(fits, 1), count)
  const centred = active - Math.floor((size - 1) / 2)
  const start = Math.min(Math.max(centred, 0), count - size)
  return Array.from({ length: size }, (_, i) => start + i)
}

export type TabletState = 'online' | 'standby' | 'offline'

export function tabletState(player: PlayerStatus): TabletState {
  if (!player.online) return 'offline'
  return player.awake ? 'online' : 'standby'
}
