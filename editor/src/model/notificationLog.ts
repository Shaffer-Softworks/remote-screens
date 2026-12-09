// The add-on's notification log: what was sent, and what each tablet did with it.

import type { NotificationButton, NotificationRequest } from './notifications'

export type NotificationKind = 'banner' | 'alert' | 'announcement'
export type NotificationSource = 'automation' | 'editor' | 'announcement'
export type TabletStatus =
  | 'sent'
  | 'queued'
  | 'unsupported'
  | 'failed'
  | 'offline'
  | 'acknowledged'
  | 'closed'
  | 'pressed'
  | 'played'
  | 'expired'
  | 'replaced'

export interface TabletEvent {
  /** Epoch milliseconds. */
  at: number
  status: TabletStatus
  /** The button pressed, or what closed it. */
  detail?: string | null
}

export interface TabletDelivery {
  deviceId: string
  name: string
  status: TabletStatus
  read?: boolean
  dismissed?: boolean
  events?: TabletEvent[]
}

export interface LoggedNotification {
  id: string
  /** Epoch milliseconds. */
  at: number
  kind: NotificationKind
  source: NotificationSource
  title: string
  message?: string
  level?: 'info' | 'warning' | 'danger' | string
  icon?: string | null
  camera?: string | null
  buttons?: NotificationButton[]
  tag?: string | null
  /** Seconds; 0 for an alert that waits to be acknowledged. */
  timeout?: number
  wake?: boolean
  request?: NotificationRequest | null
  mediaUrl?: string | null
  deliveries?: TabletDelivery[]
}

export interface NotificationLogSettings {
  retentionDays: number
  logAnnouncements: boolean
  showPullTab: boolean
  allTablets: boolean
  shadeTablets: string[]
}

export interface NotificationLogResponse {
  entries: LoggedNotification[]
  settings: NotificationLogSettings
}

export interface NotificationLogQuery {
  tablet?: string
  kind?: NotificationKind | ''
  level?: string
  /** Epoch milliseconds. */
  since?: number
  search?: string
}

export const DEFAULT_LOG_SETTINGS: NotificationLogSettings = {
  retentionDays: 7,
  logAnnouncements: true,
  showPullTab: true,
  allTablets: true,
  shadeTablets: [],
}

export function logQueryString(query: NotificationLogQuery): string {
  const parameters = new URLSearchParams()
  if (query.tablet) parameters.set('tablet', query.tablet)
  if (query.kind) parameters.set('kind', query.kind)
  if (query.level) parameters.set('level', query.level)
  if (query.since != null) parameters.set('since', String(query.since))
  if (query.search?.trim()) parameters.set('search', query.search.trim())
  const text = parameters.toString()
  return text ? `?${text}` : ''
}

export function deliveryOf(entry: LoggedNotification, deviceId: string): TabletDelivery | undefined {
  return entry.deliveries?.find(delivery => delivery.deviceId === deviceId)
}

export function isUntilAcknowledged(entry: LoggedNotification): boolean {
  return entry.kind === 'alert' && (entry.timeout ?? 0) === 0
}

/** An alert still on a tablet's screen, waiting for someone to acknowledge it. */
export function isOpenOn(entry: LoggedNotification, delivery: TabletDelivery): boolean {
  return isUntilAcknowledged(entry) && delivery.status === 'sent' && !delivery.dismissed
}

export function isOpenAnywhere(entry: LoggedNotification): boolean {
  return (entry.deliveries ?? []).some(delivery => isOpenOn(entry, delivery))
}

export function kindLabel(entry: LoggedNotification): string {
  if (entry.kind === 'announcement') return 'Spoken'
  const name = entry.kind === 'alert' ? 'Alert' : 'Banner'
  if (isUntilAcknowledged(entry)) return `${name}, until acknowledged`
  return `${name}, ${entry.timeout ?? 0} s`
}

export function sourceLabel(entry: LoggedNotification): string {
  switch (entry.source) {
    case 'editor':
      return 'Sent from the editor'
    case 'announcement':
      return 'Home Assistant announcement'
    default:
      return entry.tag ? `Automation · ${entry.tag}` : 'Automation'
  }
}

const STATUS_LABELS: Record<TabletStatus, string> = {
  sent: 'Sent',
  queued: 'Queued',
  unsupported: 'App too old',
  failed: 'Failed',
  offline: 'Offline',
  acknowledged: 'Acknowledged',
  closed: 'Closed',
  pressed: 'Pressed',
  played: 'Played',
  expired: 'Expired',
  replaced: 'Replaced',
}

export type StatusTone = 'good' | 'waiting' | 'bad' | 'none'

export interface StatusCell {
  label: string
  tone: StatusTone
}

/** What one tablet's column shows for a row. */
export function statusCell(entry: LoggedNotification, deviceId: string): StatusCell {
  const delivery = deliveryOf(entry, deviceId)
  if (!delivery) return { label: 'Not sent', tone: 'none' }
  if (isOpenOn(entry, delivery)) return { label: 'Open', tone: 'bad' }
  const pressed = delivery.status === 'pressed' ? lastEvent(delivery)?.detail : undefined
  const label = pressed ? `Pressed ${pressed}` : STATUS_LABELS[delivery.status] ?? delivery.status
  return { label, tone: statusTone(delivery.status) }
}

function statusTone(status: TabletStatus): StatusTone {
  switch (status) {
    case 'queued':
      return 'waiting'
    case 'expired':
    case 'replaced':
      return 'none'
    case 'unsupported':
    case 'failed':
    case 'offline':
      return 'bad'
    default:
      return 'good'
  }
}

function lastEvent(delivery: TabletDelivery): TabletEvent | undefined {
  const events = delivery.events ?? []
  return events[events.length - 1]
}

export function formatTime(at: number, now: number = Date.now()): string {
  const date = new Date(at)
  const time = date.toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' })
  if (new Date(now).toDateString() === date.toDateString()) return time
  return `${date.toLocaleDateString(undefined, { weekday: 'short', day: 'numeric', month: 'short' })} ${time}`
}

const EVENT_VERBS: Record<TabletStatus, string> = {
  sent: 'Sent',
  queued: 'Queued until it reconnects',
  unsupported: 'Not shown: the app is too old',
  failed: 'Failed to send',
  offline: 'Not sent: offline',
  acknowledged: 'Acknowledged',
  closed: 'Closed',
  pressed: 'Pressed',
  played: 'Played',
  expired: 'Expired while queued',
  replaced: 'Replaced while queued by a newer one',
}

/** One tablet's timeline, such as "Sent 5:31 PM · Acknowledged 5:33 PM". */
export function timeline(delivery: TabletDelivery, now: number = Date.now()): string {
  const events = delivery.events ?? []
  if (!events.length) return EVENT_VERBS[delivery.status] ?? delivery.status
  return events
    .map(event => {
      const verb = EVENT_VERBS[event.status] ?? event.status
      const detail = event.detail && event.detail !== 'shade' ? ` (${event.detail})` : event.detail === 'shade' ? ' in the shade' : ''
      return `${verb}${detail} ${formatTime(event.at, now)}`
    })
    .join(' · ')
}

/** Who pressed a button, and when: one line per press across tablets. */
export function buttonPresses(entry: LoggedNotification, now: number = Date.now()): string[] {
  const presses: { at: number; text: string }[] = []
  for (const delivery of entry.deliveries ?? []) {
    for (const event of delivery.events ?? []) {
      if (event.status === 'pressed' && event.detail)
        presses.push({ at: event.at, text: `${event.detail} pressed on ${delivery.name} at ${formatTime(event.at, now)}` })
      if (event.status === 'acknowledged')
        presses.push({ at: event.at, text: `Acknowledged on ${delivery.name} at ${formatTime(event.at, now)}` })
    }
  }
  return presses.sort((first, second) => first.at - second.at).map(press => press.text)
}

export interface LogStats {
  today: number
  openAlerts: number
  queued: number
  /** Names of the tablets something waits for. */
  queuedFor: string[]
}

export function logStats(entries: LoggedNotification[], now: number = Date.now()): LogStats {
  const today = new Date(now).toDateString()
  const queuedFor = new Set<string>()
  let queued = 0
  for (const entry of entries) {
    for (const delivery of entry.deliveries ?? []) {
      if (delivery.status !== 'queued') continue
      queued += 1
      queuedFor.add(delivery.name)
    }
  }
  return {
    today: entries.filter(entry => new Date(entry.at).toDateString() === today).length,
    openAlerts: entries.filter(isOpenAnywhere).length,
    queued,
    queuedFor: [...queuedFor].sort(),
  }
}

/** The tablets that appear as columns: the paired ones, then any the log names that are gone now. */
export function tabletColumns(
  paired: { deviceId: string; name: string }[],
  entries: LoggedNotification[],
): { deviceId: string; name: string }[] {
  const columns = new Map(paired.map(tablet => [tablet.deviceId, tablet.name]))
  for (const entry of entries) {
    for (const delivery of entry.deliveries ?? []) {
      if (!columns.has(delivery.deviceId)) columns.set(delivery.deviceId, delivery.name)
    }
  }
  return [...columns].map(([deviceId, name]) => ({ deviceId, name }))
}

const LAST_SEEN_KEY = 'rs.notificationsSeen'

export function lastSeen(storage: Pick<Storage, 'getItem'> | undefined = globalThis.localStorage): number {
  const value = Number(storage?.getItem(LAST_SEEN_KEY) ?? 0)
  return Number.isFinite(value) ? value : 0
}

export function markSeen(at: number, storage: Pick<Storage, 'setItem'> | undefined = globalThis.localStorage): void {
  storage?.setItem(LAST_SEEN_KEY, String(at))
}

/** The tab's badge: what arrived since the Notifications tab was last open, plus alerts still waiting. */
export function unseenCount(entries: LoggedNotification[], seenAt: number): number {
  return entries.filter(entry => entry.at > seenAt || isOpenAnywhere(entry)).length
}

export const WHEN_CHOICES = [
  { label: 'Last hour', hours: 1 },
  { label: 'Last 24 hours', hours: 24 },
  { label: 'Last 7 days', hours: 24 * 7 },
  { label: 'Everything kept', hours: 0 },
] as const

/** Copies a logged notification as a Home Assistant service call, for pasting into an automation. */
export function serviceCallYaml(entry: LoggedNotification): string | undefined {
  const request = entry.request
  if (!request) return undefined
  const lines = ['action: remote_screens.send_notification', 'data:']
  lines.push(request.all ? '  all: true' : '  # screens: pick the tablets')
  lines.push(`  title: ${JSON.stringify(request.title)}`)
  if (request.message) lines.push(`  message: ${JSON.stringify(request.message)}`)
  if (request.presentation && request.presentation !== 'banner') lines.push(`  presentation: ${request.presentation}`)
  if (request.level && request.level !== 'info') lines.push(`  level: ${request.level}`)
  if (request.timeout != null) lines.push(`  timeout: ${request.timeout}`)
  if (request.camera) lines.push(`  camera: ${request.camera}`)
  if (request.wake) lines.push('  wake: true')
  if (request.tag) lines.push(`  tag: ${JSON.stringify(request.tag)}`)
  return lines.join('\n')
}
