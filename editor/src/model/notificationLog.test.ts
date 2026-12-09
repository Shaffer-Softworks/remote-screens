import { describe, expect, it } from 'vitest'
import {
  buttonPresses,
  kindLabel,
  lastSeen,
  logQueryString,
  logStats,
  markSeen,
  serviceCallYaml,
  statusCell,
  tabletColumns,
  timeline,
  unseenCount,
  type LoggedNotification,
} from './notificationLog'

const NOW = new Date(2026, 11, 8, 17, 40).getTime()
const MINUTE = 60_000

const leak: LoggedNotification = {
  id: 'leak',
  at: NOW - 9 * MINUTE,
  kind: 'alert',
  source: 'automation',
  title: 'Leak under the kitchen sink',
  level: 'danger',
  timeout: 0,
  deliveries: [
    { deviceId: 'kitchen', name: 'Kitchen', status: 'sent', events: [{ at: NOW - 9 * MINUTE, status: 'sent' }] },
    {
      deviceId: 'hall',
      name: 'Hallway',
      status: 'acknowledged',
      events: [
        { at: NOW - 9 * MINUTE, status: 'sent' },
        { at: NOW - 7 * MINUTE, status: 'acknowledged', detail: 'shade' },
      ],
    },
    { deviceId: 'office', name: 'Office', status: 'queued' },
  ],
}

const garage: LoggedNotification = {
  id: 'garage',
  at: NOW - 2 * 24 * 60 * MINUTE,
  kind: 'banner',
  source: 'editor',
  title: 'Garage open',
  timeout: 10,
  request: { title: 'Garage open', message: '', targets: [], all: true, presentation: 'banner', level: 'warning', timeout: 10, wake: false },
  deliveries: [
    {
      deviceId: 'kitchen',
      name: 'Kitchen',
      status: 'pressed',
      events: [
        { at: NOW - 2 * 24 * 60 * MINUTE, status: 'sent' },
        { at: NOW - 2 * 24 * 60 * MINUTE + MINUTE, status: 'pressed', detail: 'Close it' },
      ],
    },
  ],
}

describe('notification log', () => {
  it('shows an until-acknowledged alert as open where nobody answered it', () => {
    expect(statusCell(leak, 'kitchen')).toEqual({ label: 'Open', tone: 'bad' })
    expect(statusCell(leak, 'hall')).toEqual({ label: 'Acknowledged', tone: 'good' })
    expect(statusCell(leak, 'office')).toEqual({ label: 'Queued', tone: 'waiting' })
    expect(statusCell(leak, 'bedroom')).toEqual({ label: 'Not sent', tone: 'none' })
  })

  it('names the button a tablet pressed', () => {
    expect(statusCell(garage, 'kitchen').label).toBe('Pressed Close it')
    expect(buttonPresses(garage, NOW)[0]).toMatch(/^Close it pressed on Kitchen at /)
    expect(buttonPresses(leak, NOW)[0]).toMatch(/^Acknowledged on Hallway at /)
  })

  it('describes the kind and how long it stays', () => {
    expect(kindLabel(leak)).toBe('Alert, until acknowledged')
    expect(kindLabel(garage)).toBe('Banner, 10 s')
    expect(kindLabel({ ...garage, kind: 'announcement' })).toBe('Spoken')
  })

  it('counts today, open alerts and what waits for offline tablets', () => {
    expect(logStats([leak, garage], NOW)).toEqual({ today: 1, openAlerts: 1, queued: 1, queuedFor: ['Office'] })
  })

  it('mutes copies that expired or were replaced while queued, and stops waiting for them', () => {
    const fridge: LoggedNotification = {
      id: 'fridge',
      at: NOW - 30 * MINUTE,
      kind: 'banner',
      source: 'automation',
      title: 'Fridge door closed',
      timeout: 8,
      deliveries: [
        {
          deviceId: 'office',
          name: 'Office',
          status: 'expired',
          events: [{ at: NOW - 30 * MINUTE, status: 'expired', detail: 'add-on restarted' }],
        },
        { deviceId: 'hall', name: 'Hallway', status: 'replaced' },
      ],
    }

    expect(statusCell(fridge, 'office')).toEqual({ label: 'Expired', tone: 'none' })
    expect(statusCell(fridge, 'hall')).toEqual({ label: 'Replaced', tone: 'none' })
    expect(timeline(fridge.deliveries![0], NOW)).toMatch(/^Expired while queued \(add-on restarted\) /)
    expect(logStats([fridge], NOW).queued).toBe(0)
  })

  it('lists paired tablets first, then tablets only the log remembers', () => {
    const columns = tabletColumns([{ deviceId: 'hall', name: 'Hallway' }], [leak])
    expect(columns.map(column => column.name)).toEqual(['Hallway', 'Kitchen', 'Office'])
  })

  it('reads a timeline in order, saying where it was acknowledged', () => {
    const hall = leak.deliveries![1]
    expect(timeline(hall, NOW)).toMatch(/^Sent .* · Acknowledged in the shade /)
    expect(timeline(leak.deliveries![2], NOW)).toBe('Queued until it reconnects')
  })

  it('badges what is new since the tab was last open, and alerts still waiting', () => {
    const store = new Map<string, string>()
    const storage = { getItem: (key: string) => store.get(key) ?? null, setItem: (key: string, value: string) => void store.set(key, value) }
    expect(lastSeen(storage)).toBe(0)
    expect(unseenCount([leak, garage], 0)).toBe(2)
    markSeen(NOW, storage)
    expect(unseenCount([leak, garage], lastSeen(storage))).toBe(1)
  })

  it('builds the query string with only what is set', () => {
    expect(logQueryString({})).toBe('')
    expect(logQueryString({ tablet: 'kitchen', kind: 'alert', since: 5, search: ' leak ' })).toBe(
      '?tablet=kitchen&kind=alert&since=5&search=leak',
    )
  })

  it('copies a sent notification as a service call', () => {
    expect(serviceCallYaml(garage)).toContain('action: remote_screens.send_notification')
    expect(serviceCallYaml(garage)).toContain('level: warning')
    expect(serviceCallYaml({ ...garage, request: null })).toBeUndefined()
  })
})
