// Page-level edits that work on the screen model alone: copying a page, moving a tile between grid pages, and
// which pages already show an entity.

import { firstFree, fitsAt } from './grid'
import { clone, walk } from './nodes'
import { newTileId } from './tiles'
import type { GridSize, Page, Screen, Tile } from './types'

/** The longest page title the page panel takes. */
const MAX_TITLE = 40

let seq = 0
export function newPageId(): string {
  seq = (seq + 1) % 1000
  return `p${Date.now().toString(36)}${seq.toString(36)}`
}

/**
 * A copy of [page] under [pageId], titled "… copy", with new ids for its tiles and components. It is never the home
 * page, and its background image is left for the caller to copy, since the add-on stores the file by page id.
 */
export function copyPage(page: Page, pageId: string): Page {
  const copy = JSON.parse(JSON.stringify(page)) as Page
  copy.id = pageId
  copy.title = `${page.title} copy`.slice(0, MAX_TITLE)
  copy.tiles = copy.tiles.map(tile => ({ ...tile, id: newTileId() }))
  if (copy.root) copy.root = clone(copy.root)
  delete copy.backgroundImage
  return copy
}

/** The grid pages [tile] can move to from [from]: every other page that is not free-form. */
export function moveTargets(screen: Screen, from: Page): Page[] {
  return screen.pages.filter(page => page.id !== from.id && !page.root)
}

/**
 * Moves [tile] from [from] to the grid page [to]. It keeps its cell when that is free there, else takes the first
 * free spot of its size. Returns false, and moves nothing, when [to] has no room for it.
 */
export function moveTileToPage(tile: Tile, from: Page, to: Page, grid: GridSize): boolean {
  if (to.root || to.id === from.id || to.tiles.some(other => other.full)) return false
  if (tile.full) {
    if (to.tiles.length) return false
  } else {
    const spot = fitsAt(to.tiles, grid, tile.col, tile.row, tile.w, tile.h)
      ? { col: tile.col, row: tile.row }
      : firstFree(to.tiles, grid, tile.w, tile.h)
    if (!spot) return false
    Object.assign(tile, spot)
  }
  from.tiles = from.tiles.filter(other => other.id !== tile.id)
  to.tiles.push(tile)
  return true
}

/** The entities [page] shows: its tiles, and on a free-form page its bound components and cards. */
export function entitiesOn(page: Page): Set<string> {
  const entityIds = new Set<string>()
  for (const tile of page.tiles) if (tile.entityId) entityIds.add(tile.entityId)
  if (page.root) {
    for (const node of walk(page.root)) {
      if (node.bind?.entityId) entityIds.add(node.bind.entityId)
      if (node.tile?.entityId) entityIds.add(node.tile.entityId)
    }
  }
  return entityIds
}

/** The pages of [screen] that already show each entity, in screen order. */
export function entityPages(screen: Screen): Map<string, Page[]> {
  const pagesByEntity = new Map<string, Page[]>()
  for (const page of screen.pages) {
    for (const entityId of entitiesOn(page)) {
      pagesByEntity.set(entityId, [...(pagesByEntity.get(entityId) ?? []), page])
    }
  }
  return pagesByEntity
}

/** A short note for the entity library: "on this page", "on Kitchen", or "on Kitchen +2". Empty when unused. */
export function usedNote(pages: Page[] | undefined, current: Page): string {
  if (!pages?.length) return ''
  if (pages.some(page => page.id === current.id)) return 'on this page'
  const more = pages.length > 1 ? ` +${pages.length - 1}` : ''
  return `on ${pages[0].title}${more}`
}
