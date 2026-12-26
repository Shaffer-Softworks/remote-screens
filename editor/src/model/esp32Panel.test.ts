import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { dashboardPlayers, dashboardScreens, dashboardThemes } from '../../dev/dashboardFixtures'
import Esp32PanelsDialog from '../components/Esp32PanelsDialog.vue'
import ScreensView from '../components/ScreensView.vue'
import { state } from '../store'
import { canAskForCode, codeDigits, panelMessage } from './esp32Panel'
import { setThemes } from './palette'

vi.mock('./icons', () => ({ iconPath: () => '' }))

const info = {
  version: 'test',
  demo: false,
  connected: true,
  language: 'en',
  haVersion: 'test',
  locationName: 'Test home',
}

beforeEach(() => {
  setThemes(structuredClone(dashboardThemes))
  state.layout = { schemaVersion: 1, screens: structuredClone(dashboardScreens), preferences: {} }
  state.players = structuredClone(dashboardPlayers)
  state.info = info
})

describe('ESP32 panels', () => {
  it('says what to do about a panel that cannot be paired', () => {
    expect(panelMessage({ state: 'needs_update', waitSeconds: 0 })).toContain('needs an update')
    expect(panelMessage({ state: 'wait', waitSeconds: 20 })).toContain('in 20 seconds')
    expect(panelMessage({ state: 'wait', waitSeconds: 1 })).toContain('in 1 second.')
  })

  it('offers a new code only when the panel can show one', () => {
    expect(canAskForCode({ state: 'wrong_code' })).toBe(true)
    expect(canAskForCode({ state: 'waiting_for_code' })).toBe(false)
    expect(canAskForCode({ state: 'needs_update' })).toBe(false)
    expect(canAskForCode({ state: 'connected' })).toBe(false)
  })

  it('takes the digits of a typed code', () => {
    expect(codeDigits(' 123-456 ')).toBe('123456')
    expect(codeDigits('12345678')).toBe('123456')
  })

  it('shows the button only where the add-on can run panels', async () => {
    expect(await renderToString(createSSRApp(ScreensView))).not.toContain('ESP32 panels')
    state.info = { ...info, esp32Panels: true }
    expect(await renderToString(createSSRApp(ScreensView))).toContain('ESP32 panels')
  })

  it('asks for an address and a screen', async () => {
    const html = await renderToString(createSSRApp(Esp32PanelsDialog))
    expect(html).toContain('aria-labelledby="esp32-title"')
    expect(html).toContain('Panel address')
    expect(html).toContain(dashboardScreens[0].name)
  })
})
