import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { dashboardPlayers, dashboardScreens, dashboardThemes } from '../../dev/dashboardFixtures'
import AlternateDashboard from '../components/AlternateDashboard.vue'
import ScreensView from '../components/ScreensView.vue'
import { state } from '../store'
import { chooseDashboardLayout, dashboardLayout } from './dashboardLayout'
import { setThemes } from './palette'

vi.mock('./icons', () => ({ iconPath: () => '' }))

beforeEach(() => {
  setThemes(structuredClone(dashboardThemes))
  state.layout = { schemaVersion: 1, screens: structuredClone(dashboardScreens), preferences: {} }
  state.players = structuredClone(dashboardPlayers)
  state.info = null
  chooseDashboardLayout('current')
})

describe('dashboard layout switch', () => {
  it('keeps the production layout until the new one is chosen', () => {
    expect(dashboardLayout.value).toBe('current')
    chooseDashboardLayout('new')
    expect(dashboardLayout.value).toBe('new')
    chooseDashboardLayout('current')
    expect(dashboardLayout.value).toBe('current')
  })

  it('offers the switch on the production page without replacing it', async () => {
    const html = await renderToString(createSSRApp(ScreensView))
    expect(html).toContain('aria-label="Dashboard layout"')
    expect(html).toContain('Current')
    expect(html).toContain('New')
    expect(html).toContain('aria-label="Settings"')
  })

  it('renders the new layout as its own page', async () => {
    const html = await renderToString(createSSRApp(AlternateDashboard))
    expect(html).toContain('class="dashboard layout-new"')
    expect(html).toContain('>Settings<')
    expect(html).toContain('GitHub')
    expect(html).toContain('Each row is one tablet and the screen it shows.')
    expect(html).not.toContain('class="pairing"')
  })
})
