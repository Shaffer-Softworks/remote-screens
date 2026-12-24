import { readFileSync, writeFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { describe, expect, it } from 'vitest'
import { MAX_DEPTH, MAX_NODES, count, depth, walk } from './nodes'
import { freeTitle, starterPage, starterRoot, STARTER_PAGES } from './starterPages'
import type { Page } from './types'

const WIDE = 1280
const SIZES = [
  { widthDp: WIDE, heightDp: 800 },
  { widthDp: 480, heightDp: 800 },
]
const fixturePath = fileURLToPath(
  new URL('../../../tests/fixtures/starter_pages.json', import.meta.url),
)

/** Every starter page in both sizes, with ids that do not change from run to run. */
function samples() {
  return STARTER_PAGES.flatMap(({ kind }) =>
    SIZES.map(size => {
      const page = starterPage(kind, size.widthDp, [])
      page.id = `${kind}-${size.widthDp}`
      let number = 0
      for (const node of walk(page.root!)) node.id = `${page.id}-${number++}`
      return { ...size, page }
    }),
  )
}

describe('starter pages', () => {
  // The server's StarterPagesTest checks and draws this file. After changing a page: UPDATE_FIXTURES=1 npx vitest run
  it('are the ones the server was tested with', () => {
    const made = `${JSON.stringify(samples(), null, 1)}\n`
    if (process.env.UPDATE_FIXTURES) writeFileSync(fixturePath, made)
    expect(JSON.parse(readFileSync(fixturePath, 'utf8'))).toEqual(JSON.parse(made))
  })

  for (const { kind } of STARTER_PAGES) {
    for (const { widthDp } of SIZES) {
      it(`${kind} at ${widthDp} dp stays in the limits, links nothing and says what to link`, () => {
        const root = starterRoot(kind, widthDp)
        const nodes = [...walk(root)]
        expect(count(root)).toBeLessThan(MAX_NODES)
        expect(depth(root)).toBeLessThan(MAX_DEPTH)
        expect(nodes.some(node => node.bind || node.tile || node.tap || node.hold)).toBe(false)
        expect(nodes.some(node => node.props.text?.startsWith('Link '))).toBe(true)
        expect(root.type).toBe(widthDp === WIDE ? 'row' : 'column')
      })

      it(`${kind} at ${widthDp} dp takes its colours from the theme`, () => {
        for (const node of walk(starterRoot(kind, widthDp))) {
          const colours = [node.props.color, node.style.background, node.style.borderColor]
          for (const colour of colours) expect(colour ?? '').not.toMatch(/^#/)
        }
      })
    }
  }

  it('can be added twice without sharing a title or an id', () => {
    const pages: Page[] = []
    for (let i = 0; i < 3; i++) pages.push(starterPage('home', WIDE, pages))
    expect(pages.map(page => page.title)).toEqual(['Home', 'Home 2', 'Home 3'])
    expect(new Set(pages.map(page => page.id)).size).toBe(3)
    const nodeIds = pages.flatMap(page => [...walk(page.root!)].map(node => node.id))
    expect(new Set(nodeIds).size).toBe(nodeIds.length)
  })

  it('compares titles without case', () => {
    expect(freeTitle('Room', [{ title: 'room' }, { title: 'Room 2' }])).toBe('Room 3')
  })
})
