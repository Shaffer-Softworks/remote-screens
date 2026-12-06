import { describe, expect, it } from 'vitest'
import { newTile } from './tiles'
import { fromClipboard, nudge, placeCopies, toClipboard } from './tileSelection'
import type { Tile } from './types'

const GRID = { cols: 4, rows: 3 }

function tileAt(col: number, row: number, w = 1, h = 1): Tile {
  return { ...newTile({ entityId: 'light.kitchen' }, col, row), col, row, w, h, full: undefined }
}

describe('the clipboard', () => {
  it('round-trips tiles', () => {
    const tiles = [tileAt(0, 0), tileAt(1, 0)]

    expect(fromClipboard(toClipboard(tiles))).toEqual(tiles)
  })

  it('ignores text that is not tiles', () => {
    expect(fromClipboard('hello')).toBeNull()
    expect(fromClipboard('{"other": 1}')).toBeNull()
    expect(fromClipboard('{"remoteScreensTiles": [{"id": 3}]}')).toBeNull()
  })
})

describe('placeCopies', () => {
  it('keeps the cells when they are free, with new ids', () => {
    const tiles = [tileAt(2, 1), tileAt(3, 1)]

    const copies = placeCopies(tiles, [], GRID)!

    expect(copies.map(copy => [copy.col, copy.row])).toEqual([
      [2, 1],
      [3, 1],
    ])
    expect(copies.map(copy => copy.id)).not.toContain(tiles[0].id)
  })

  it('moves the group to the first spot where it fits whole', () => {
    const copies = placeCopies([tileAt(0, 0), tileAt(1, 0)], [tileAt(0, 0)], GRID)!

    expect(copies.map(copy => [copy.col, copy.row])).toEqual([
      [1, 0],
      [2, 0],
    ])
  })

  it('splits the group when it only fits apart', () => {
    const others = [
      tileAt(1, 0),
      tileAt(3, 0),
      tileAt(1, 1),
      tileAt(3, 1),
      tileAt(1, 2),
      tileAt(3, 2),
    ]

    const copies = placeCopies([tileAt(0, 0), tileAt(1, 0)], others, GRID)!

    expect(copies.map(copy => [copy.col, copy.row])).toEqual([
      [0, 0],
      [2, 0],
    ])
  })

  it('places nothing when there is no room', () => {
    expect(
      placeCopies([tileAt(0, 0, 2, 2)], [tileAt(0, 0, 4, 2), tileAt(0, 2, 3, 1)], GRID),
    ).toBeNull()
  })

  it('pastes a full-page tile only alone onto an empty page', () => {
    const full = { ...tileAt(0, 0), full: true }

    expect(placeCopies([full], [], GRID)).toHaveLength(1)
    expect(placeCopies([full], [tileAt(0, 0)], GRID)).toBeNull()
    expect(placeCopies([full, tileAt(1, 1)], [], GRID)).toBeNull()
  })
})

describe('nudge', () => {
  it('moves the selection together', () => {
    const tiles = [tileAt(0, 0), tileAt(1, 0)]

    expect(nudge(tiles, [], GRID, 1, 1)).toBe(true)

    expect(tiles.map(tile => [tile.col, tile.row])).toEqual([
      [1, 1],
      [2, 1],
    ])
  })

  it('moves nothing when one tile would leave the grid or overlap', () => {
    const tiles = [tileAt(2, 0), tileAt(3, 0)]

    expect(nudge(tiles, [], GRID, 1, 0)).toBe(false)
    expect(nudge([tileAt(0, 0)], [tileAt(0, 1)], GRID, 0, 1)).toBe(false)
    expect(tiles.map(tile => tile.col)).toEqual([2, 3])
  })
})
