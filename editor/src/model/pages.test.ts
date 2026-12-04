import { describe, expect, it } from 'vitest'
import { newRoot, nodeForEntity, walk } from './nodes'
import { copyPage, entityPages, moveTargets, moveTileToPage, usedNote } from './pages'
import { newTile } from './tiles'
import type { Page, Screen, Tile } from './types'

const GRID = { cols: 4, rows: 3 }

function tileAt(entityId: string, col: number, row: number, w = 1, h = 1): Tile {
  return { ...newTile({ entityId }, col, row), col, row, w, h, full: undefined }
}

function gridPage(id: string, tiles: Tile[] = []): Page {
  return { id, title: id, tiles }
}

function screenOf(...pages: Page[]): Screen {
  return { id: 's', pages, homePage: pages[0].id, grid: GRID } as unknown as Screen
}

describe('copyPage', () => {
  it('copies a grid page with new ids and no background file', () => {
    const page: Page = {
      ...gridPage('p1', [tileAt('light.kitchen', 0, 0)]),
      title: 'Kitchen',
      backgroundImage: '123',
      hidden: true,
    }

    const copy = copyPage(page, 'p2')

    expect(copy.id).toBe('p2')
    expect(copy.title).toBe('Kitchen copy')
    expect(copy.hidden).toBe(true)
    expect(copy.backgroundImage).toBeUndefined()
    expect(copy.tiles[0].entityId).toBe('light.kitchen')
    expect(copy.tiles[0].id).not.toBe(page.tiles[0].id)
    copy.tiles[0].col = 3
    expect(page.tiles[0].col).toBe(0)
  })

  it('gives a free-form copy new component ids', () => {
    const root = newRoot()
    root.children.push(nodeForEntity('light.kitchen'))
    const page: Page = { ...gridPage('p1'), root }

    const copy = copyPage(page, 'p2')

    const before = new Set([...walk(root)].map(node => node.id))
    expect([...walk(copy.root!)].some(node => before.has(node.id))).toBe(false)
  })

  it('keeps the title within 40 characters', () => {
    expect(copyPage({ ...gridPage('p1'), title: 'x'.repeat(40) }, 'p2').title).toHaveLength(40)
  })
})

describe('moveTileToPage', () => {
  it('keeps the cell when it is free on the other page', () => {
    const tile = tileAt('light.kitchen', 2, 1)
    const from = gridPage('a', [tile])
    const to = gridPage('b')

    expect(moveTileToPage(tile, from, to, GRID)).toBe(true)

    expect(from.tiles).toEqual([])
    expect(to.tiles).toEqual([tile])
    expect([tile.col, tile.row]).toEqual([2, 1])
  })

  it('takes the first free spot when its cell is taken', () => {
    const tile = tileAt('light.kitchen', 0, 0)
    const from = gridPage('a', [tile])
    const to = gridPage('b', [tileAt('light.hall', 0, 0)])

    expect(moveTileToPage(tile, from, to, GRID)).toBe(true)

    expect([tile.col, tile.row]).toEqual([1, 0])
  })

  it('moves nothing when the other page is full', () => {
    const tile = tileAt('light.kitchen', 0, 0, 2, 2)
    const from = gridPage('a', [tile])
    const to = gridPage('b', [tileAt('light.hall', 0, 0, 4, 2), tileAt('light.porch', 0, 2, 4, 1)])

    expect(moveTileToPage(tile, from, to, GRID)).toBe(false)

    expect(from.tiles).toEqual([tile])
    expect(to.tiles).toHaveLength(2)
  })

  it('moves a full-page tile only to an empty page', () => {
    const tile = { ...tileAt('weather.home', 0, 0), full: true }
    const from = gridPage('a', [tile])

    const taken = gridPage('b', [tileAt('light.hall', 0, 0)])

    expect(moveTileToPage(tile, from, taken, GRID)).toBe(false)
    expect(moveTileToPage(tile, from, gridPage('c'), GRID)).toBe(true)
  })

  it('offers only the other grid pages', () => {
    const from = gridPage('a')
    const free = { ...gridPage('f'), root: newRoot() }
    const other = gridPage('b')

    expect(moveTargets(screenOf(from, free, other), from)).toEqual([other])
  })
})

describe('entity library notes', () => {
  const kitchen = { ...gridPage('k', [tileAt('light.kitchen', 0, 0)]), title: 'Kitchen' }
  const root = newRoot()
  root.children.push(nodeForEntity('light.kitchen'), nodeForEntity('sensor.outside'))
  const lounge = { ...gridPage('l'), title: 'Lounge', root }
  const empty = { ...gridPage('e'), title: 'Empty' }
  const used = entityPages(screenOf(kitchen, lounge, empty))

  it('finds entities on grid tiles and free-form components', () => {
    expect(used.get('light.kitchen')).toEqual([kitchen, lounge])
    expect(used.get('sensor.outside')).toEqual([lounge])
  })

  it('says this page first, then the first other page and how many more', () => {
    expect(usedNote(used.get('light.kitchen'), kitchen)).toBe('on this page')
    expect(usedNote(used.get('light.kitchen'), empty)).toBe('on Kitchen +1')
    expect(usedNote(used.get('sensor.outside'), empty)).toBe('on Lounge')
    expect(usedNote(used.get('light.unused'), empty)).toBe('')
  })
})
