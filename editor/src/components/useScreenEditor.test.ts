import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createSSRApp, defineComponent, h, ref } from 'vue'
import { renderToString } from 'vue/server-renderer'
import type { Screen } from '../model/types'
import { dirty, editing, open } from '../store'
import { useScreenEditor, type ScreenEditorOptions } from './useScreenEditor'

function screen(id = 'kitchen'): Screen {
  return {
    id,
    name: 'Kitchen',
    grid: { cols: 4, rows: 2 },
    homePage: 'home',
    settings: { darkMode: false },
    topBar: { show: true },
    pages: [
      { id: 'home', title: 'Home', tiles: [] },
      { id: 'lights', title: 'Lights', tiles: [] },
    ],
  } as unknown as Screen
}

/** The editor's state as a design sets it up. There is no DOM here, so nothing is mounted. */
async function setUp(options: Partial<ScreenEditorOptions> = {}) {
  let editor: ReturnType<typeof useScreenEditor> | undefined
  const design = defineComponent({
    setup() {
      editor = useScreenEditor({ onShowSettings: () => {}, ...options })
      return () => h('div')
    },
  })
  await renderToString(createSSRApp(design))
  return editor!
}

describe('screen editor state', () => {
  beforeEach(() => {
    vi.stubGlobal('confirm', () => true)
    open(screen())
  })
  afterEach(() => {
    open(null)
    vi.unstubAllGlobals()
  })

  it('adds a tile at the first free spot and selects it', async () => {
    const editor = await setUp()
    editor.add({ kind: 'clock' })
    const [tile] = editor.page.value.tiles
    expect(tile).toMatchObject({ kind: 'clock', col: 0, row: 0 })
    expect(editor.selected.value?.id).toBe(tile.id)
    expect(dirty.value).toBe(true)
  })

  it('puts a tile in the cell that was picked', async () => {
    const editor = await setUp()
    editor.add({ kind: 'clock' }, { col: 2, row: 1 })
    expect(editor.page.value.tiles[0]).toMatchObject({ col: 2, row: 1 })
  })

  it('opens a new page and asks for its settings', async () => {
    const shown: string[] = []
    const editor = await setUp({ onShowSettings: panel => shown.push(panel) })
    editor.addPage('free')
    expect(editor.free.value).toBe(true)
    expect(editor.screen.value.pages).toHaveLength(3)
    expect(shown).toEqual(['page'])
  })

  it('adds a starter page for the size on show, which undo takes away again', async () => {
    const editor = await setUp()
    editor.addPage('home')
    editor.addPage('home')
    expect(editor.screen.value.pages.map(page => page.title)).toEqual([
      'Home',
      'Lights',
      'Home 2',
      'Home 3',
    ])
    expect(editor.page.value.root?.type).toBe('row')
    // Nothing watches for edits here, so the step is recorded by handing the screen over.
    editor.carryOver()
    const after = await setUp()
    after.undo()
    expect(after.screen.value.pages.map(page => page.id)).toEqual(['home', 'lights'])
    expect(after.page.value.id).toBe('home')
    after.redo()
    expect(after.screen.value.pages).toHaveLength(4)
  })

  it('lays a starter page out in one column for a narrow screen', async () => {
    const editor = await setUp()
    editor.screen.value.designSize = { widthDp: 480, heightDp: 800 }
    editor.deviceKey.value = 'custom'
    editor.addPage('room')
    expect(editor.page.value.root?.type).toBe('column')
  })

  it('tells the design when something is picked by hand, not when the selection is cleared', async () => {
    const onPick = vi.fn()
    const editor = await setUp({ onPick })
    editor.add({ kind: 'clock' })
    expect(onPick).not.toHaveBeenCalled()
    editor.selectOnly(editor.page.value.tiles[0].id)
    editor.selectOnly(null)
    editor.design.select(null)
    expect(onPick).toHaveBeenCalledTimes(1)
  })

  it('hands unsaved edits, undo and the page to the other design', async () => {
    const before = await setUp()
    before.pageId.value = 'lights'
    before.previewDark.value = true
    before.add({ kind: 'clock' })
    before.carryOver()

    const after = await setUp()
    expect(dirty.value).toBe(true)
    expect(after.page.value.id).toBe('lights')
    expect(after.previewDark.value).toBe(true)
    expect(after.page.value.tiles).toHaveLength(1)
    expect(after.canUndo.value).toBe(true)
    after.undo()
    expect(after.page.value.tiles).toHaveLength(0)
    expect(dirty.value).toBe(false)
  })

  it('starts afresh on another screen, and when nothing was carried', async () => {
    const before = await setUp()
    before.add({ kind: 'clock' })
    before.carryOver()
    open(screen('hall'))
    expect((await setUp()).canUndo.value).toBe(false)
    editing.value = screen()
    expect((await setUp()).canUndo.value).toBe(false)
  })

  it('leaves the theme alone while another tab covers the canvas', async () => {
    const { activeThemeId } = await import('../model/palette')
    activeThemeId.value = 'other'
    await setUp({ active: ref(false) })
    expect(activeThemeId.value).toBe('other')
  })
})
