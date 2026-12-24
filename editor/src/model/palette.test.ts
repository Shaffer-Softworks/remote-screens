import { beforeEach, describe, expect, it } from 'vitest'
import {
  PASTELS,
  activeThemeId,
  alphaOf,
  colorOf,
  cssColor,
  packHex,
  pastel,
  rgbOf,
  setThemes,
  themeById,
  themeVars,
} from './palette'
import type { ResolvedTheme } from './types'

function theme(id: string, page: string, teal: string): ResolvedTheme {
  return {
    id,
    name: id,
    base: id,
    builtin: true,
    dark: true,
    roles: { page, card_header: '#494949', scrim: '#CC000000' },
    pastels: { teal, yellow: '#FFC94D' },
    overrides: { roles: {}, pastels: {} },
  }
}

describe('theme palette', () => {
  beforeEach(() => {
    setThemes([theme('rpi', '#494949', '#14E1BA'), theme('light', '#EDEBE7', '#0F9E84')])
    activeThemeId.value = 'rpi'
  })

  it('looks keys up in the active theme, pastels first', () => {
    expect(colorOf('page')).toBe('#494949')
    expect(colorOf('teal')).toBe('#14E1BA')
    expect(colorOf('nope')).toBeUndefined()
    expect(colorOf(undefined)).toBeUndefined()
    activeThemeId.value = 'light'
    expect(colorOf('page')).toBe('#EDEBE7')
    expect(pastel(undefined, 'fan').color).toBe('#0F9E84')
  })

  it('takes an explicit theme over the active one', () => {
    expect(colorOf('page', themeById('light'))).toBe('#EDEBE7')
  })

  it('falls back to the default theme for an unknown id', () => {
    expect(themeById('gone')?.id).toBe('rpi')
  })

  it('picks a tile pastel from its key, its domain, or teal', () => {
    expect(pastel('yellow', 'fan')).toEqual({ key: 'yellow', color: '#FFC94D' })
    expect(pastel(undefined, 'light').key).toBe('yellow')
    expect(pastel('bogus', undefined).key).toBe('teal')
  })

  it('takes a hex colour of its own wherever a key goes', () => {
    expect(colorOf('#ABCDEF')).toBe('#ABCDEF')
    expect(colorOf('#80ABCDEF')).toBe('#ABCDEF80')
    expect(pastel('#ABCDEF', 'light')).toEqual({ key: '#ABCDEF', color: '#ABCDEF' })
    expect(rgbOf('#80ABCDEF')).toBe('#abcdef')
    expect(rgbOf('teal')).toBe('#14e1ba')
    expect(rgbOf(undefined)).toBe('#000000')
  })

  it('reads and packs alpha in the add-on order', () => {
    expect(alphaOf('#80ABCDEF')).toBe(0x80)
    expect(alphaOf('#ABCDEF')).toBe(0xff)
    expect(alphaOf('scrim')).toBe(0xcc)
    expect(alphaOf(undefined)).toBe(0xff)
    expect(packHex('#abcdef', 0x80)).toBe('#80ABCDEF')
    expect(packHex('#ABCDEF', 0xff)).toBe('#ABCDEF')
    expect(packHex('#abcdef')).toBe('#ABCDEF')
  })

  it('keeps the pastel list in step with the active theme', () => {
    expect(PASTELS.find(pastel => pastel.key === 'teal')?.color).toBe('#14E1BA')
    activeThemeId.value = 'light'
    expect(PASTELS.find(pastel => pastel.key === 'teal')?.color).toBe('#0F9E84')
  })

  it('turns the add-on alpha order into CSS and names CSS variables', () => {
    expect(cssColor('#CC000000')).toBe('#000000CC')
    expect(cssColor('#123456')).toBe('#123456')
    const vars = themeVars(themeById('rpi'))
    expect(vars['--rc-card-header']).toBe('#494949')
    expect(vars['--rc-scrim']).toBe('#000000CC')
    expect(vars['--rc-p-teal']).toBe('#14E1BA')
  })

  it('names the panel style, or the plain cards of a theme without one', () => {
    const plain = theme('rpi', '#494949', '#14E1BA')
    plain.roles = { ...plain.roles, key_on: '#14E1BA', key_on_ink: '#2F2E2E' }
    expect(themeVars(plain)).toMatchObject({
      '--rc-card-corner': '10px',
      '--rc-card-edge-width': '2px',
      '--rc-fill': '#14E1BA',
      '--rc-fill-ink': '#2F2E2E',
    })
    const slate = {
      ...plain,
      roles: { ...plain.roles, accent_dark: '#077C6A', ink: '#F1F4F5' },
      panels: { corner: 16, border: 1, fill: 'accent_dark', fillInk: 'ink' },
    }
    expect(themeVars(slate)).toMatchObject({
      '--rc-card-corner': '16px',
      '--rc-card-edge-width': '1px',
      '--rc-fill': '#077C6A',
      '--rc-fill-ink': '#F1F4F5',
    })
  })
})
