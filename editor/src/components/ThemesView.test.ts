import { afterEach, describe, expect, it } from 'vitest'
import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { themes } from '../model/palette'
import type { PanelStyle, ResolvedTheme } from '../model/types'
import { vRange } from '../range'
import ThemesView from './ThemesView.vue'

const panels: PanelStyle = { corner: 16, border: 1, fill: 'accent_dark', fillInk: 'ink' }

function theme(id: string, base: string, builtin: boolean, style?: PanelStyle): ResolvedTheme {
  return {
    id, name: id, base, builtin, dark: true,
    roles: { page: '#101010', accent: '#14C4A8', accent_dark: '#077C6A', ink: '#FFFFFF' },
    pastels: { yellow: '#FFCB5C' },
    overrides: { roles: builtin ? {} : { accent: '#FF00AA' }, pastels: {} },
    panels: style ?? null,
  }
}

/** The Themes page showing `shown`: it opens on the first theme. */
async function page(shown: ResolvedTheme, ...others: ResolvedTheme[]): Promise<string> {
  themes.value = [shown, ...others]
  return renderToString(createSSRApp(ThemesView).directive('range', vRange))
}

describe('theme preview', () => {
  afterEach(() => {
    themes.value = []
  })

  it.each(['slate', 'slate-amber', 'slate-indigo', 'slate-light'])('draws %s with the left bar', async id => {
    const html = await page(theme(id, id, true, panels))
    expect(html).toContain('panel-preview')
    expect(html).not.toContain('pv-nav')
  })

  it.each(['rpi', 'light', 'oled', 'contrast'])('draws %s with the bottom bar', async id => {
    const html = await page(theme(id, id, true))
    expect(html).toContain('pv-nav')
    expect(html).not.toContain('panel-preview')
  })

  it('draws a theme made from Slate as panels, in its own colours', async () => {
    const html = await page(theme('mine', 'slate', false, panels), theme('slate', 'slate', true, panels))
    expect(html).toContain('panel-preview')
    expect(html).toContain('--rc-accent:#FF00AA')
  })
})
