import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { dashboardPlayers, dashboardScreens, dashboardThemes } from '../../dev/dashboardFixtures'
import Esp32PanelsDialog from '../components/Esp32PanelsDialog.vue'
import ScreensView from '../components/ScreensView.vue'
import { state } from '../store'
import { calibrationButtons, calibrationMessage, canAskForCode, codeDigits, hasOtherShape, panelMessage, panelsToAdd, ROTATIONS, rotationName } from './esp32Panel'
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

  it('offers the panels it found, except those that were added', () => {
    const porch = { name: 'remote-screens-78d5f8', address: '10.0.0.5', board: 'ESP32-3248S035C' }
    const desk = { name: 'remote-screens-c4d664', address: '10.0.0.50', board: 'E32R32P' }
    expect(panelsToAdd([porch, desk], [])).toEqual([porch, desk])
    expect(panelsToAdd([porch, desk], [{ address: '10.0.0.5' }])).toEqual([desk])
    expect(panelsToAdd([porch, desk], [{ address: '10.0.0.5:18300' }])).toEqual([desk])
    expect(panelsToAdd([porch, desk], [{ address: 'Remote-Screens-C4D664.local' }])).toEqual([porch])
  })

  it('names a rotation after the shape of the page', () => {
    const names = (width?: number, height?: number) =>
      ROTATIONS.map(degrees => rotationName(degrees, { width, height }))
    expect(names(320, 480)).toEqual([
      'Portrait (0°)', 'Landscape (90°)', 'Portrait, upside down (180°)', 'Landscape, other way (270°)',
    ])
    expect(names(800, 480)).toEqual([
      'Landscape (0°)', 'Portrait (90°)', 'Landscape, upside down (180°)', 'Portrait, other way (270°)',
    ])
    expect(names(720, 720)).toEqual(['0°', '90°', '180°', '270°'])
    expect(names()).toEqual(['0°', '90°', '180°', '270°'])
  })

  it('warns when a screen was designed for the other shape', () => {
    const tall = { designSize: { widthDp: 320, heightDp: 480 } }
    expect(hasOtherShape({ widthDp: 320, heightDp: 480 }, tall)).toBe(false)
    expect(hasOtherShape({ widthDp: 480, heightDp: 320 }, tall)).toBe(true)
    expect(hasOtherShape({ widthDp: 480, heightDp: 320 }, {})).toBe(false)
    expect(hasOtherShape({ widthDp: 480, heightDp: 480 }, tall)).toBe(false)
    expect(hasOtherShape(undefined, tall)).toBe(false)
  })

  it('offers what can be done about the touch', () => {
    const connected = { state: 'connected', calibrated: false } as const
    expect(calibrationButtons({ state: 'connected' })).toEqual([])
    expect(calibrationButtons(connected)).toEqual(['calibrate'])
    expect(calibrationButtons({ ...connected, calibration: 'running' })).toEqual(['stop'])
    expect(calibrationButtons({ ...connected, calibrated: true, calibration: 'done' })).toEqual(['calibrate', 'reset'])
    expect(calibrationButtons({ state: 'offline', calibrated: true })).toEqual(['reset'])
    expect(calibrationButtons({ state: 'unpaired', calibrated: false })).toEqual([])
  })

  it('says how a calibration goes', () => {
    expect(calibrationMessage({})).toBe('')
    expect(calibrationMessage({ calibration: null })).toBe('')
    expect(calibrationMessage({ calibration: 'failed' })).toContain('nothing has changed')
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
