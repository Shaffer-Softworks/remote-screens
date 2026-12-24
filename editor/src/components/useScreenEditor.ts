// The state behind an open screen: its page and selection, undo history, shortcuts, page edits, preview and save.
// Both designs of the web UI use it, so an edit works the same in either.

import {
  computed,
  onBeforeUnmount,
  onMounted,
  provide,
  ref,
  watch,
  watchEffect,
  type Ref,
} from 'vue'
import { api } from '../api'
import { DESIGN, useDesigner, type DesignContext } from '../model/design'
import { PRESETS, clampDp, presetOf, toDp, toPx } from '../model/devices'
import { carrySession, takeSession } from '../model/editorSession'
import { firstFree, fitsAt, MAX_CELLS, MIN_CELLS, reflow } from '../model/grid'
import { history } from '../model/history'
import { DEFAULT_THEME, activeThemeId } from '../model/palette'
import { fromGrid, newRoot } from '../model/nodes'
import { copyPage, newPageId } from '../model/pages'
import { starterPage, type NewPageKind } from '../model/starterPages'
import { newTile } from '../model/tiles'
import {
  TILE_GROUP,
  fromClipboard,
  nudge,
  placeCopies,
  toClipboard,
} from '../model/tileSelection'
import type { Page, Screen, Tile, TileSource } from '../model/types'
import { attempt, dirty, editing, playersOf, save, toast } from '../store'

export interface ScreenEditorOptions {
  /** Shows the settings of the page or the screen, after an action that leads there. */
  onShowSettings(panel: 'page' | 'screen'): void
  /** Whether the canvas is on show; false while another tab covers it. */
  active?: Ref<boolean>
  /** A tile or component was picked by hand, on the canvas or in the tree. */
  onPick?(): void
}

export function useScreenEditor(options: ScreenEditorOptions) {
  const active = computed(() => options.active?.value ?? true)
  const screen = computed(() => editing.value!)
  const carried = takeSession(screen.value.id)
  const pageId = ref(carried?.pageId ?? screen.value.homePage)
  const page = computed<Page>(
    () => screen.value.pages.find(entry => entry.id === pageId.value) ?? screen.value.pages[0],
  )
  const selectedId = ref<string | null>(null)
  const selected = computed<Tile | undefined>(() =>
    page.value.tiles.find(tile => tile.id === selectedId.value),
  )

  const free = computed(() => page.value.root !== undefined)

  /** Every selected grid tile; [selectedId] is the last one picked, whose drawer shows when it is alone. */
  const selection = ref<string[]>([])
  watch(selectedId, id => {
    if (id === null) selection.value = []
    else if (!selection.value.includes(id)) selection.value = [id]
  })
  const selectedTiles = computed(() =>
    page.value.tiles.filter(tile => selection.value.includes(tile.id)),
  )

  function selectOnly(id: string | null): void {
    selection.value = id ? [id] : []
    selectedId.value = id
    if (id) options.onPick?.()
  }

  function toggleTile(id: string): void {
    const next = selection.value.includes(id)
      ? selection.value.filter(entry => entry !== id)
      : [...selection.value, id]
    selection.value = next
    selectedId.value = next.at(-1) ?? null
    if (next.length) options.onPick?.()
  }

  provide(TILE_GROUP, { ids: computed(() => new Set(selection.value)), toggle: toggleTile })
  const designer = useDesigner(page, toast)
  const design: DesignContext = {
    ...designer,
    select(id) {
      designer.select(id)
      if (id) options.onPick?.()
    },
  }
  provide(DESIGN, design)
  const node = design.selected
  const view = ref<'design' | 'split' | 'code'>('design')

  const previewDark = ref(carried?.previewDark ?? screen.value.settings.darkMode)
  watchEffect(() => {
    if (!active.value) return
    const settings = screen.value.settings
    activeThemeId.value = (previewDark.value ? settings.darkTheme : settings.theme) ?? DEFAULT_THEME
  })
  const sameTheme = computed(
    () =>
      (screen.value.settings.theme ?? DEFAULT_THEME) ===
      (screen.value.settings.darkTheme ?? DEFAULT_THEME),
  )
  function chooseDarkTheme(): void {
    options.onShowSettings('screen')
  }

  watch(pageId, () => {
    selectedId.value = null
    design.select(null)
  })

  const past = carried?.past ?? history<Screen>()
  if (carried) past.record(screen.value)
  else past.reset(screen.value)
  const canUndo = ref(past.canUndo())
  const canRedo = ref(past.canRedo())
  let settle: ReturnType<typeof setTimeout> | undefined
  function record(): void {
    clearTimeout(settle)
    settle = undefined
    if (editing.value) past.record(editing.value)
    canUndo.value = past.canUndo()
    canRedo.value = past.canRedo()
  }
  watch(
    () => JSON.stringify(editing.value),
    () => {
      clearTimeout(settle)
      settle = setTimeout(record, 400)
    },
  )
  function restore(snapshot: Screen | undefined): void {
    if (!snapshot) return
    editing.value = snapshot
    canUndo.value = past.canUndo()
    canRedo.value = past.canRedo()
  }
  function undo(): void {
    if (settle) record()
    restore(past.undo())
  }
  function redo(): void {
    if (settle) record()
    restore(past.redo())
  }

  /** Keeps undo, the page and the preview for the other design, which opens the same screen next. */
  function carryOver(): void {
    record()
    carrySession({
      screenId: screen.value.id,
      pageId: page.value.id,
      previewDark: previewDark.value,
      deviceKey: deviceKey.value,
      past,
    })
  }

  /** Shortcuts belong to the canvas, not to another tab or a dialog open over it. */
  const takesShortcuts = () => active.value && !document.querySelector('dialog[open]')

  function onKey(e: KeyboardEvent): void {
    if (!takesShortcuts()) return
    const typing = (e.target as HTMLElement | null)?.closest(
      'input, textarea, select, [contenteditable]',
    )
    const mod = e.metaKey || e.ctrlKey
    const key = e.key.toLowerCase()
    if (mod && (key === 'z' || key === 'y')) {
      if (typing) return
      e.preventDefault()
      if (key === 'y' || e.shiftKey) redo()
      else undo()
      return
    }
    if (typing) return
    if (e.key === 'Escape') {
      design.select(null)
      selectedId.value = null
      return
    }
    if (!free.value) return onGridKey(e)
    if (mod && key === 'd') {
      e.preventDefault()
      design.duplicateSelected()
    } else if ((e.key === 'Delete' || e.key === 'Backspace') && node.value) {
      e.preventDefault()
      design.removeSelected()
    } else if (e.key === 'ArrowUp' || e.key === 'ArrowDown') {
      e.preventDefault()
      if (e.altKey) design.shift(e.key === 'ArrowUp' ? -1 : 1)
      else design.step(e.key === 'ArrowUp' ? 'prev' : 'next')
    } else if (e.key === 'ArrowLeft' || e.key === 'ArrowRight') {
      e.preventDefault()
      design.step(e.key === 'ArrowLeft' ? 'parent' : 'child')
    }
  }

  const ARROWS: Record<string, [number, number]> = {
    ArrowLeft: [-1, 0],
    ArrowRight: [1, 0],
    ArrowUp: [0, -1],
    ArrowDown: [0, 1],
  }

  /** On a grid page: arrows move the selected tiles a cell, Delete removes them. */
  function onGridKey(e: KeyboardEvent): void {
    const tiles = selectedTiles.value
    if (!tiles.length) return
    const step = ARROWS[e.key]
    if (step) {
      e.preventDefault()
      const others = page.value.tiles.filter(tile => !tiles.includes(tile))
      nudge(tiles, others, screen.value.grid, step[0], step[1])
    } else if (e.key === 'Delete' || e.key === 'Backspace') {
      e.preventDefault()
      removeTiles(tiles.map(tile => tile.id))
    }
  }

  /** Whether a copy or paste belongs to a field or selected text rather than to the tiles. */
  function isTextClipboard(e: ClipboardEvent): boolean {
    const target = e.target as HTMLElement | null
    return (
      !!target?.closest('input, textarea, select, [contenteditable]') || !!getSelection()?.toString()
    )
  }

  function onCopy(e: ClipboardEvent): void {
    if (!takesShortcuts() || free.value || isTextClipboard(e) || !selectedTiles.value.length) return
    e.preventDefault()
    e.clipboardData?.setData('text/plain', toClipboard(selectedTiles.value))
    const count = selectedTiles.value.length
    toast(count === 1 ? 'Copied the tile' : `Copied ${count} tiles`)
  }

  function onCut(e: ClipboardEvent): void {
    if (!takesShortcuts() || free.value || isTextClipboard(e) || !selectedTiles.value.length) return
    onCopy(e)
    removeTiles(selectedTiles.value.map(tile => tile.id))
  }

  function onPaste(e: ClipboardEvent): void {
    if (!takesShortcuts() || free.value || isTextClipboard(e)) return
    const tiles = fromClipboard(e.clipboardData?.getData('text/plain') ?? '')
    if (!tiles) return
    e.preventDefault()
    const copies = placeCopies(tiles, page.value.tiles, screen.value.grid)
    if (!copies) return toast('No room for these tiles on this page')
    page.value.tiles.push(...copies)
    selection.value = copies.map(copy => copy.id)
    selectedId.value = copies.at(-1)!.id
  }

  onMounted(() => {
    window.addEventListener('keydown', onKey)
    window.addEventListener('copy', onCopy)
    window.addEventListener('cut', onCut)
    window.addEventListener('paste', onPaste)
  })
  onBeforeUnmount(() => {
    window.removeEventListener('keydown', onKey)
    window.removeEventListener('copy', onCopy)
    window.removeEventListener('cut', onCut)
    window.removeEventListener('paste', onPaste)
    clearTimeout(settle)
  })

  const CUSTOM = 'custom'
  const devices = computed(() => [
    ...playersOf(screen.value.id)
      .filter(player => player.widthDp > 0)
      .map(player => ({
        key: `p:${player.deviceId}`,
        label: player.name,
        w: player.widthDp,
        h: player.heightDp,
      })),
    ...PRESETS,
    {
      key: CUSTOM,
      label: 'Custom size',
      w: screen.value.designSize?.widthDp ?? 1280,
      h: screen.value.designSize?.heightDp ?? 800,
    },
  ])
  function firstDevice(): string {
    const tablet = devices.value.find(device => device.key.startsWith('p:'))
    if (tablet) return tablet.key
    const own = screen.value.designSize
    return own ? (presetOf(own)?.key ?? CUSTOM) : PRESETS[0].key
  }
  const deviceKey = ref(carried?.deviceKey ?? firstDevice())
  const device = computed(
    () => devices.value.find(entry => entry.key === deviceKey.value) ?? devices.value[0],
  )

  function pickDevice(key: string): void {
    if (key === CUSTOM && !screen.value.designSize)
      screen.value.designSize = { widthDp: device.value.w, heightDp: device.value.h }
    deviceKey.value = key
  }
  const customDpi = ref(0)
  const shownSize = (dp: number) => (customDpi.value ? toPx(dp, customDpi.value) : dp)
  function setCustom(dim: 'widthDp' | 'heightDp', value: number): void {
    const old = screen.value.designSize ?? { widthDp: device.value.w, heightDp: device.value.h }
    screen.value.designSize = {
      ...old,
      [dim]: clampDp(customDpi.value ? toDp(value, customDpi.value) : value, old[dim]),
    }
  }
  function rotateCustom(): void {
    const designSize = screen.value.designSize
    if (designSize)
      screen.value.designSize = { widthDp: designSize.heightDp, heightDp: designSize.widthDp }
  }

  const moved = computed(() => {
    const placed = reflow(page.value.tiles, screen.value.grid)
    const ids = new Set(
      placed
        .filter(
          placement =>
            !placement.tile.full &&
            (placement.col !== placement.tile.col ||
              placement.row !== placement.tile.row ||
              placement.w !== placement.tile.w ||
              placement.h !== placement.tile.h),
        )
        .map(placement => placement.tile.id),
    )
    const dropped = page.value.tiles.length - placed.length
    return { ids, dropped }
  })

  function resize(cols: number, rows: number): void {
    screen.value.grid = {
      cols: Math.min(Math.max(cols, MIN_CELLS), MAX_CELLS),
      rows: Math.min(Math.max(rows, MIN_CELLS), MAX_CELLS),
    }
  }

  function add(source: TileSource, at?: { col: number; row: number }): void {
    const tile = newTile(source, 0, 0)
    const tiles = page.value.tiles
    const grid = screen.value.grid
    if (tile.full) {
      if (tiles.length) return toast('A full-page tile needs a page of its own')
    } else {
      const place = (w: number, h: number) =>
        at && fitsAt(tiles, grid, at.col, at.row, w, h) ? at : firstFree(tiles, grid, w, h)
      let spot = place(tile.w, tile.h)
      if (!spot) {
        spot = place(1, 1)
        tile.w = 1
        tile.h = 1
      }
      if (!spot) return toast('This page is full')
      tile.col = spot.col
      tile.row = spot.row
    }
    tiles.push(tile)
    selectedId.value = tile.id
  }

  function moveTile(id: string, col: number, row: number): void {
    const tile = page.value.tiles.find(entry => entry.id === id)
    if (tile) Object.assign(tile, { col, row })
  }

  function removeTiles(ids: string[]): void {
    page.value.tiles = page.value.tiles.filter(tile => !ids.includes(tile.id))
    selectOnly(null)
  }

  function removeTile(id: string): void {
    page.value.tiles = page.value.tiles.filter(tile => tile.id !== id)
    selectedId.value = null
  }

  function emptyPage(kind: 'free' | 'grid'): Page {
    const newPage: Page = {
      id: newPageId(),
      title: `Page ${screen.value.pages.length + 1}`,
      tiles: [],
    }
    if (kind === 'free') newPage.root = newRoot()
    return newPage
  }

  /** Adds an empty page or a starter page, laid out for the size the canvas draws the screen at, and opens it. */
  function addPage(kind: NewPageKind): void {
    const newPage =
      kind === 'free' || kind === 'grid'
        ? emptyPage(kind)
        : starterPage(kind, device.value.w, screen.value.pages)
    screen.value.pages.push(newPage)
    pageId.value = newPage.id
    options.onShowSettings('page')
  }

  function convert(): void {
    const currentPage = page.value
    if (currentPage.root) {
      if (!confirm(`Make ${currentPage.title} a grid page? Its components are removed.`)) return
      delete currentPage.root
      currentPage.tiles = []
      design.select(null)
      return
    }
    currentPage.root = fromGrid(currentPage, screen.value.grid.cols, screen.value.grid.rows)
    currentPage.tiles = []
    selectedId.value = null
  }

  /** Adds a copy of this page after it and opens it. Its background file is copied by the add-on's page id. */
  function duplicatePage(): void {
    const source = page.value
    const copy = copyPage(source, newPageId())
    const pages = screen.value.pages
    pages.splice(pages.indexOf(source) + 1, 0, copy)
    pageId.value = copy.id
    selectedId.value = null
    design.select(null)
    if (source.backgroundImage) void copyBackground(source.id, source.backgroundImage, copy.id)
  }

  async function copyBackground(fromPageId: string, token: string, toPageId: string): Promise<void> {
    const screenId = screen.value.id
    const saved = await attempt(async () =>
      api.uploadPageBackground(
        screenId,
        toPageId,
        await api.pageBackground(screenId, fromPageId, token),
      ),
    )
    const copy = screen.value.pages.find(entry => entry.id === toPageId)
    if (saved && copy) copy.backgroundImage = saved.backgroundImage
  }

  function deletePage(): void {
    if (screen.value.pages.length === 1) return
    if (page.value.tiles.length && !confirm(`Delete ${page.value.title} and its tiles?`)) return
    const id = page.value.id
    screen.value.pages = screen.value.pages.filter(entry => entry.id !== id)
    if (screen.value.homePage === id) screen.value.homePage = screen.value.pages[0].id
    pageId.value = screen.value.homePage
  }

  const previewOn = ref('')
  async function preview(): Promise<void> {
    const id = previewOn.value || playersOf(screen.value.id).find(player => player.online)?.deviceId
    if (!id) return toast('No tablet is online to preview on')
    const shown = await attempt(async () => {
      await api.preview(id, JSON.parse(JSON.stringify(screen.value)))
      return true
    })
    if (shown) toast('Shown on the tablet until it is saved or reloaded')
  }

  const online = computed(() => playersOf(screen.value.id).filter(player => player.online))

  return {
    screen,
    page,
    pageId,
    free,
    selectedId,
    selected,
    selectedTiles,
    selectOnly,
    design,
    node,
    view,
    previewDark,
    sameTheme,
    chooseDarkTheme,
    canUndo,
    canRedo,
    undo,
    redo,
    carryOver,
    deviceKey,
    devices,
    device,
    pickDevice,
    customDpi,
    shownSize,
    setCustom,
    rotateCustom,
    moved,
    resize,
    add,
    moveTile,
    removeTile,
    addPage,
    convert,
    duplicatePage,
    deletePage,
    previewOn,
    preview,
    online,
    dirty,
    save,
  }
}
