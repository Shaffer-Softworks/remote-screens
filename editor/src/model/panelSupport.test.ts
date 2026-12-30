import { beforeEach, describe, expect, it, vi } from 'vitest'
import { computed, createSSRApp, ref, type Component } from 'vue'
import { renderToString } from 'vue/server-renderer'
import {
  dashboardEntities,
  dashboardPlayers,
  dashboardScreens,
  dashboardThemes,
} from '../../dev/dashboardFixtures'
import AlternateDashboard from '../components/AlternateDashboard.vue'
import AdbPanel from '../components/AdbPanel.vue'
import AttributesPanel from '../components/AttributesPanel.vue'
import ComponentPalette from '../components/ComponentPalette.vue'
import DeviceInfoDialog from '../components/DeviceInfoDialog.vue'
import EntityLibrary from '../components/EntityLibrary.vue'
import NotificationComposer from '../components/NotificationComposer.vue'
import PagePanel from '../components/PagePanel.vue'
import ScreenPreview from '../components/ScreenPreview.vue'
import ScreenPanel from '../components/ScreenPanel.vue'
import ScreensView from '../components/ScreensView.vue'
import StageTablets from '../components/stage/StageTablets.vue'
import TileDrawer from '../components/TileDrawer.vue'
import { state } from '../store'
import { DESIGN } from './design'
import { newNode } from './nodes'
import { setThemes } from './palette'
import {
  drawsTile,
  isForPanelsOnly,
  nodeNote,
  offersComponent,
  offersTap,
  tileNote,
  wifiNote,
} from './panelSupport'
import { newTile } from './tiles'
import type { PanelSupport, PlayerStatus, Screen } from './types'

vi.mock('./icons', () => ({ iconPath: () => '' }))

const support: PanelSupport = {
  components: ['column', 'row', 'box', 'flow', 'text', 'tile', 'slider', 'switch'],
  tileKinds: ['clock', 'sensor'],
  tileDomains: ['light', 'sensor'],
  tileOptions: ['graph', 'stream', 'map'],
  droppedProps: ['marquee'],
  kindsWithoutCard: ['camera', 'person'],
  maxTiles: 2,
}

let screen: Screen

/** Shows the screen on these devices: a tablet, a panel, or both. */
function shownOn(...devices: ('tablet' | 'panel')[]): void {
  state.players = devices.map((device): PlayerStatus => ({
    ...structuredClone(dashboardPlayers[1]),
    deviceId: device,
    name: `Test ${device}`,
    screenId: screen.id,
    online: true,
    panel: device === 'panel',
  }))
}

function html(component: Component, props: Record<string, unknown> = {}): Promise<string> {
  const app = createSSRApp(component, props)
  for (const name of ['range', 'color']) app.directive(name, { getSSRProps: () => ({}) })
  app.provide(DESIGN, { select: () => {}, addComponent: () => {} } as never)
  return renderToString(app)
}

beforeEach(() => {
  setThemes(structuredClone(dashboardThemes))
  state.layout = { schemaVersion: 1, screens: structuredClone(dashboardScreens), preferences: {} }
  state.entities = [
    ...structuredClone(dashboardEntities),
    { entityId: 'climate.hall', name: 'Hall thermostat', state: 'heat', domain: 'climate' },
  ]
  state.info = {
    version: 'test',
    demo: false,
    connected: true,
    language: 'en',
    haVersion: 'test',
    locationName: 'Home',
    esp32Panels: true,
    panelSupport: support,
  }
  screen = state.layout.screens[0]
  screen.navBar ??= {}
  screen.drawer ??= {}
})

describe('a screen for panels alone', () => {
  it('is one that only panels show', () => {
    shownOn('panel')
    expect(isForPanelsOnly(screen.id)).toBe(true)
    shownOn('panel', 'tablet')
    expect(isForPanelsOnly(screen.id)).toBe(false)
    shownOn()
    expect(isForPanelsOnly(screen.id)).toBe(false)
  })

  const TABLET_ONLY = [
    'Notifications',
    'Navigation drawer',
    'Follow the tablet',
    'Back to the home page after',
    'On waking, open',
    'Screensaver',
    'Wake on proximity',
    'Wake on face',
    'listens for a wake word',
    'Tablet sensors',
    'Kiosk',
  ]
  const EVERYWHERE = [
    'Show the top bar',
    'People at home',
    'Wi‑Fi signal',
    'Show the navigation bar',
    'Brightness',
    'Dark theme',
    'Dim after',
    'Standby brightness',
    'Turn the screen off in',
    'Night mode',
    'Night brightness',
    'Dark at night',
  ]

  it('hides the settings that only a tablet has, and changes none', async () => {
    screen.settings.nightStart = '22:00'
    screen.settings.nightEnd = '07:00'
    screen.settings.kiosk = true
    screen.settings.assist = true
    screen.settings.nightBrightness = 7
    delete screen.settings.screensaver
    const before = JSON.stringify(screen)
    shownOn('panel')
    const page = await html(ScreenPanel, { screen })
    for (const label of TABLET_ONLY) expect(page, label).not.toContain(label)
    for (const label of EVERYWHERE) expect(page, label).toContain(label)
    expect(page).toContain('Only ESP32 panels show this screen')
    expect(page).toContain('Rotate Test panel')
    expect(page).toContain('a backlight that cannot dim')
    expect(JSON.stringify(screen)).toBe(before)
  })

  it.each([[['tablet']], [['tablet', 'panel']], [[]]] as ('tablet' | 'panel')[][][])(
    'keeps every setting when %j show it',
    async devices => {
      screen.settings.nightStart = '22:00'
      shownOn(...devices)
      const page = await html(ScreenPanel, { screen })
      for (const label of [...TABLET_ONLY, ...EVERYWHERE]) expect(page, label).toContain(label)
      expect(page).not.toContain('ESP32')
      expect(page.includes('Rotate Test panel')).toBe(devices.includes('panel'))
      expect(page.includes('a backlight that cannot dim')).toBe(devices.includes('panel'))
      expect(await html(PagePanel, { screen, page: screen.pages[0] })).toContain('Background image')
    },
  )

  it('offers only what a panel draws', async () => {
    const props = { screen, page: screen.pages[0] }
    shownOn('tablet', 'panel')
    expect(await html(ComponentPalette, props)).toContain('Ticker')
    const shared = await html(EntityLibrary, props)
    expect(shared).toContain('Hall thermostat')
    expect(shared).toContain('Weather panel')

    shownOn('panel')
    const palette = await html(ComponentPalette, props)
    expect(palette).toContain('Column')
    expect(palette).toContain('Scroll column')
    for (const label of ['Ticker', 'Image']) expect(palette).not.toContain(label)
    const library = await html(EntityLibrary, props)
    expect(library).toContain('Living room')
    for (const label of ['Hall thermostat', 'Weather panel']) expect(library).not.toContain(label)
    expect(await html(PagePanel, props)).not.toContain('Background image')
  })

  it('has no Settings button in its preview, and no room for one', async () => {
    delete screen.navBar!.show
    screen.navBar!.layout = 'fill'
    const preview = async (...devices: ('tablet' | 'panel')[]) => {
      shownOn(...devices)
      const text = await html(ScreenPreview, { screen, device: { w: 480, h: 800 } })
      return {
        settings: /settings</i.test(text),
        width: text.match(/class="button[^"]*" style="width:([\d.]+)px/)?.[1],
      }
    }
    const pages = screen.pages.length
    expect(await preview('panel')).toEqual({ settings: false, width: `${480 / pages}` })
    for (const devices of [['tablet'], ['tablet', 'panel'], []] as ('tablet' | 'panel')[][]) {
      expect(await preview(...devices)).toEqual({ settings: true, width: `${480 / (pages + 1)}` })
    }
  })

  it('has no long press to set, but scrolling and a border', async () => {
    const node = newNode('column')
    const tile = newTile({ entityId: 'light.living_room' }, 0, 0)
    const forms = async () =>
      (await html(AttributesPanel, { node, screen, isRoot: false })) +
      (await html(TileDrawer, { tile, screen, page: screen.pages[0] }))
    shownOn('tablet')
    const all = await forms()
    shownOn('panel')
    const few = await forms()
    for (const label of ['Long press', 'Open a URL']) {
      expect(all, label).toContain(label)
      expect(few, label).not.toContain(label)
    }
    for (const forms of [all, few]) {
      expect(forms).toContain('Border (dp)')
      expect(forms).toContain('Scrolls')
    }
  })
})

describe('what a panel draws', () => {
  it('goes by the lists of the add-on', () => {
    expect(drawsTile(support, { entityId: 'light.a' })).toBe(true)
    expect(drawsTile(support, { entityId: 'light.a', full: true })).toBe(false)
    expect(drawsTile(support, { entityId: 'sensor.a', options: { graph: 'true' } })).toBe(false)
    expect(drawsTile(support, { entityId: 'sensor.a', kind: 'history' })).toBe(false)
    expect(drawsTile(support, { kind: 'clock' })).toBe(true)
    expect(offersComponent(support, 'card')).toBe(true)
    expect(offersComponent(support, 'ticker')).toBe(false)
    expect(offersComponent(support, 'image')).toBe(false)
  })

  it('keeps a tap that is in use in its list', () => {
    expect(offersTap(null, 'url')).toBe(true)
    expect(offersTap(support, 'url')).toBe(false)
    expect(offersTap(support, 'url', 'url')).toBe(true)
    expect(offersTap(support, 'toggle')).toBe(true)
  })

  it('offers to open a card that a panel can show', () => {
    expect(offersTap(support, 'card', undefined, 'light')).toBe(true)
    expect(offersTap(support, 'card', undefined, 'camera')).toBe(false)
    expect(offersTap(support, 'card', 'card', 'camera')).toBe(true)
    expect(offersTap(null, 'card', undefined, 'camera')).toBe(true)
  })

  it('says so where a screen on a panel already uses something else', () => {
    const page = { ...screen.pages[0], tiles: [] as Screen['pages'][0]['tiles'] }
    const tiles = ['climate.hall', 'light.a', 'light.b', 'light.c'].map(entityId =>
      newTile({ entityId }, 0, 0),
    )
    page.tiles = tiles
    shownOn('tablet')
    expect(tileNote(screen.id, page, tiles[0])).toBeUndefined()
    expect(nodeNote(screen.id, newNode('image'))).toBeUndefined()
    shownOn('tablet', 'panel')
    expect(tileNote(screen.id, page, tiles[0])).toContain('leaves it out')
    expect(tileNote(screen.id, page, tiles[2])).toBeUndefined()
    expect(tileNote(screen.id, page, tiles[3])).toContain('first 2 tiles')
    expect(nodeNote(screen.id, newNode('image'))).toContain('empty space')
    expect(nodeNote(screen.id, newNode('text'))).toBeUndefined()
    const column = newNode('column')
    expect(nodeNote(screen.id, column)).toBeUndefined()
    column.props.scroll = 'true'
    expect(nodeNote(screen.id, column)).toContain('does not scroll on Test panel yet')
    state.players.forEach(player => (player.panelScroll = true))
    expect(nodeNote(screen.id, column)).toBeUndefined()
  })
})

describe('the Wi-Fi signal in the top bar', () => {
  it('says which panels need new firmware for it', async () => {
    screen.topBar.wifi = true
    shownOn('tablet')
    expect(wifiNote(screen.id)).toBeUndefined()
    shownOn('tablet', 'panel')
    expect(wifiNote(screen.id)).toContain('does not show on Test panel yet')
    expect(await html(ScreenPanel, { screen })).toContain('does not show on Test panel yet')
    screen.topBar.wifi = false
    expect(await html(ScreenPanel, { screen })).not.toContain('does not show on Test panel yet')
    state.players.forEach(player => (player.panelSignal = true))
    expect(wifiNote(screen.id)).toBeUndefined()
  })
})

describe('a panel among the devices', () => {
  it('has no controls that need the app, in any design', async () => {
    const dashboard = {
      screens: ref(state.layout!.screens),
      waiting: ref([]),
      adopted: computed(() => state.players),
      assign: ref({}),
      enrolling: ref(false),
      esp32PanelsOpen: ref(false),
      status: () => 'Online',
      screenName: () => '',
    }
    const designs = [
      () => html(ScreensView),
      () => html(AlternateDashboard),
      () => html(StageTablets, { dashboard }),
    ]
    for (const design of designs) {
      shownOn('panel')
      const panel = await design()
      shownOn('tablet')
      const tablet = await design()
      expect(tablet).toContain('Identify')
      expect(panel).not.toContain('Identify')
      expect(panel).toContain('Rotate')
      expect(tablet).not.toContain('Rotate')
    }
  })

  it('is no choice for ADB', async () => {
    shownOn('tablet', 'panel')
    const page = await html(AdbPanel)
    expect(page).toContain('Test tablet')
    expect(page).not.toContain('Test panel')
  })

  it('gets notifications, with a camera only where a tablet gets them too', async () => {
    shownOn('tablet', 'panel')
    const offered = await html(NotificationComposer, { initialTargets: [] })
    expect(offered).toContain('Test tablet')
    expect(offered).toContain('Test panel')
    const summaryFor = async (...initialTargets: string[]) =>
      (await html(NotificationComposer, { initialTargets })).includes('Camera, icon, actions and tag')
    expect(await summaryFor()).toBe(true)
    expect(await summaryFor('panel')).toBe(false)
    expect(await summaryFor('panel', 'tablet')).toBe(true)
    expect(await summaryFor(screen.id)).toBe(true)
    shownOn('panel')
    expect(await summaryFor(screen.id)).toBe(false)
  })

  it('shows only what it reports', async () => {
    shownOn('tablet', 'panel')
    const panel = await html(DeviceInfoDialog, { deviceId: 'panel' })
    const tablet = await html(DeviceInfoDialog, { deviceId: 'tablet' })
    for (const label of ['Battery level', 'Kiosk mode', 'Permissions', 'Wake word']) {
      expect(tablet, label).toContain(label)
      expect(panel, label).not.toContain(label)
    }
    for (const label of ['Display size', 'Standby after', 'Last seen'])
      expect(panel, label).toContain(label)
  })
})
