// Several grid tiles at once: moving them together, and copying them to the clipboard to paste on another page
// or screen.

import type { ComputedRef, InjectionKey } from 'vue'
import { firstFree, fitsAt } from './grid'
import { newTileId } from './tiles'
import type { GridSize, Tile } from './types'

/** The grid tiles selected together: shift-click (or Ctrl/⌘-click) adds or removes one. */
export interface TileGroup {
  ids: ComputedRef<Set<string>>
  toggle(id: string): void
}

export const TILE_GROUP: InjectionKey<TileGroup> = Symbol('tile-group')

/** Marks clipboard text as tiles from this editor, so pasting ordinary text does nothing. */
const CLIPBOARD_KEY = 'remoteScreensTiles'

/** [tiles] as clipboard text. */
export function toClipboard(tiles: Tile[]): string {
  return JSON.stringify({ [CLIPBOARD_KEY]: tiles })
}

/** The tiles in clipboard [text], or null when it holds none. */
export function fromClipboard(text: string): Tile[] | null {
  try {
    const parsed = JSON.parse(text) as Record<string, unknown> | null
    const tiles = parsed?.[CLIPBOARD_KEY]
    if (!Array.isArray(tiles) || tiles.length === 0) return null
    const valid = tiles.every(
      tile =>
        tile &&
        typeof tile === 'object' &&
        typeof (tile as Tile).id === 'string' &&
        typeof (tile as Tile).w === 'number' &&
        typeof (tile as Tile).h === 'number',
    )
    return valid ? (tiles as Tile[]) : null
  } catch {
    return null
  }
}

/**
 * Copies of [tiles] with new ids, placed on a page that already holds [others]. They keep their arrangement when it
 * fits, at their own cells or else at the first spot where the whole group fits; otherwise each takes the first free
 * spot of its size. Returns null, and places nothing, when even that leaves one out.
 */
export function placeCopies(tiles: Tile[], others: Tile[], grid: GridSize): Tile[] | null {
  if (others.some(other => other.full)) return null
  const copies = tiles.map(
    tile => ({ ...JSON.parse(JSON.stringify(tile)), id: newTileId() }) as Tile,
  )
  const full = copies.filter(copy => copy.full)
  if (full.length)
    return full.length === 1 && copies.length === 1 && others.length === 0 ? copies : null
  return asGroup(copies, others, grid) ?? oneByOne(copies, others, grid)
}

/** The copies moved as one block to the first offset where all of them fit, their own cells first. */
function asGroup(copies: Tile[], others: Tile[], grid: GridSize): Tile[] | null {
  const left = Math.min(...copies.map(copy => copy.col))
  const top = Math.min(...copies.map(copy => copy.row))
  const offsets = [{ col: left, row: top }]
  for (let row = 0; row < grid.rows; row++) {
    for (let col = 0; col < grid.cols; col++) offsets.push({ col, row })
  }
  for (const offset of offsets) {
    const moved = copies.map(copy => ({
      ...copy,
      col: copy.col - left + offset.col,
      row: copy.row - top + offset.row,
    }))
    if (moved.every(copy => fitsAt(others, grid, copy.col, copy.row, copy.w, copy.h))) return moved
  }
  return null
}

function oneByOne(copies: Tile[], others: Tile[], grid: GridSize): Tile[] | null {
  const placed: Tile[] = []
  for (const copy of copies) {
    const spot = firstFree([...others, ...placed], grid, copy.w, copy.h)
    if (!spot) return null
    placed.push({ ...copy, ...spot })
  }
  return placed
}

/**
 * Moves [tiles] together by [cols] and [rows] on a page that also holds [others]. Nothing moves, and it returns
 * false, when one of them would leave the grid or land on another tile.
 */
export function nudge(
  tiles: Tile[],
  others: Tile[],
  grid: GridSize,
  cols: number,
  rows: number,
): boolean {
  if (tiles.some(tile => tile.full)) return false
  const fits = tiles.every(tile =>
    fitsAt(others, grid, tile.col + cols, tile.row + rows, tile.w, tile.h),
  )
  if (!fits) return false
  for (const tile of tiles) {
    tile.col += cols
    tile.row += rows
  }
  return true
}
