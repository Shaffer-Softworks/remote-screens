import { expect, it, vi } from 'vitest'
import { createSSRApp, ref } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { useScreenDashboard } from '../useScreenDashboard'
import StageTools from './StageTools.vue'

vi.mock('../../model/icons', () => ({ iconPath: () => '' }))

const dashboard = () => useScreenDashboard(() => {}, ref(null), ref(null))

it('lists every tool, and opens no intercom until it is asked for', async () => {
  const html = await renderToString(createSSRApp(StageTools, { dashboard: dashboard() }))
  const list = html.slice(html.indexOf('<nav'), html.indexOf('</nav>'))
  const labels = [...list.matchAll(/<span[^>]*>([^<]+)<\/span>/g)].map(match => match[1])
  expect(labels).toEqual(['Intercom', 'Send a notification', 'ADB', 'Boot animation', 'Player app'])
  expect(html).toContain('Open intercom')
  expect(html).not.toContain('Hang up')
})

it('asks before Tools takes over from a theme with unsaved edits', () => {
  const confirmed = vi.fn(() => false)
  vi.stubGlobal('confirm', confirmed)
  const themes = ref<{ isDirty: boolean } | null>({ isDirty: true })
  const { mainTab, showThemes, showTools } = useScreenDashboard(() => {}, themes, ref(null))
  showThemes()
  showTools()
  expect(mainTab.value).toBe('themes')
  confirmed.mockReturnValue(true)
  showTools()
  expect(mainTab.value).toBe('tools')
  vi.unstubAllGlobals()
})
