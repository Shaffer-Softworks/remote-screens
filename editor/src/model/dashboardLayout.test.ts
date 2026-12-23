import { afterEach, describe, expect, it, vi } from 'vitest'

/** Loads the module again, as a new page load would, over [stored] storage. */
async function loadWith(stored: Record<string, string>) {
  vi.resetModules()
  vi.stubGlobal('localStorage', {
    getItem: (key: string) => stored[key] ?? null,
    setItem: (key: string, value: string) => (stored[key] = value),
  })
  return import('./dashboardLayout')
}

describe('dashboard layout', () => {
  afterEach(() => vi.unstubAllGlobals())

  it('starts on the current design', async () => {
    expect((await loadWith({})).dashboardLayout.value).toBe('current')
  })

  it.each(['current', 'new', 'stage'])('keeps %s for the next visit', async layout => {
    const stored: Record<string, string> = {}
    const { chooseDashboardLayout, layoutFrom } = await loadWith(stored)
    chooseDashboardLayout(layoutFrom(layout))
    expect(stored).toEqual({ 'rs.dashboardLayout': layout })
    expect((await loadWith(stored)).dashboardLayout.value).toBe(layout)
  })

  it('falls back to the current design for a layout it does not know', async () => {
    const { dashboardLayout } = await loadWith({ 'rs.dashboardLayout': 'classic' })
    expect(dashboardLayout.value).toBe('current')
  })

  it('still switches for this visit when storage is blocked', async () => {
    vi.resetModules()
    const blocked = () => {
      throw new Error('blocked')
    }
    vi.stubGlobal('localStorage', { getItem: blocked, setItem: blocked })
    const { chooseDashboardLayout, dashboardLayout } = await import('./dashboardLayout')
    chooseDashboardLayout('stage')
    expect(dashboardLayout.value).toBe('stage')
  })
})
