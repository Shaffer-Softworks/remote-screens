// The add-on's editor API. Relative, so it works under ingress.

import type {
  AreaInfo,
  Enrollment,
  EnrollmentRequest,
  EntityInfo,
  GridSize,
  Info,
  LayoutData,
  PlayerStatus,
  Preferences,
  ResolvedTheme,
  Screen,
  Theme,
} from './model/types'
import type { Esp32PanelStatus, FoundEsp32Panel } from './model/esp32Panel'
import type { Readings, ReadingsRequest } from './model/readings'
import type { ScreenFile } from './model/screenFile'
import type { NotificationRequest, NotificationResult } from './model/notifications'
import {
  logQueryString,
  type LoggedNotification,
  type NotificationLogQuery,
  type NotificationLogResponse,
  type NotificationLogSettings,
} from './model/notificationLog'

export class ApiError extends Error {}

function requestBody(body: unknown): { payload?: BodyInit; json: boolean } {
  if (body === undefined) return { json: false }
  if (typeof FormData !== 'undefined' && body instanceof FormData) return { payload: body, json: false }
  return { payload: JSON.stringify(body), json: true }
}

async function call<T>(method: string, path: string, body?: unknown): Promise<T> {
  const request = requestBody(body)
  const response = await fetch(`api/${path}`, {
    method,
    headers: request.json ? { 'Content-Type': 'application/json' } : undefined,
    body: request.payload,
  })
  if (!response.ok) {
    const text = await response.text()
    let message = text
    try {
      message = JSON.parse(text).error ?? text
    } catch {
      // not JSON
    }
    throw new ApiError(message || `${response.status} ${response.statusText}`)
  }
  if (response.status === 204) return undefined as T
  return (await response.json()) as T
}

export interface MappingUploadStatus {
  organization: string
  tokenConfigured: boolean
  status: string
  message: string
  builds: { version: string; uuid: string; uploaded: boolean }[]
}

export const api = {
  sentryMappings: () => call<MappingUploadStatus>('GET', 'sentry/mappings'),
  saveSentryMappings: (organization: string, token: string) =>
    call<MappingUploadStatus>('PUT', 'sentry/mappings', { organization, token }),
  retrySentryMappings: () => call<MappingUploadStatus>('POST', 'sentry/mappings'),
  clearSentryMappings: () => call<MappingUploadStatus>('DELETE', 'sentry/mappings'),
  sendNotification: (request: NotificationRequest) =>
    call<NotificationResult>('POST', 'notifications', request),
  notificationLog: (query: NotificationLogQuery = {}) =>
    call<NotificationLogResponse>('GET', `notifications/log${logQueryString(query)}`),
  clearLoggedNotification: (id: string) =>
    call<void>('DELETE', `notifications/log/${encodeURIComponent(id)}`),
  clearNotificationLog: () => call<void>('DELETE', 'notifications/log'),
  resendLoggedNotification: (id: string) =>
    call<NotificationResult>('POST', `notifications/log/${encodeURIComponent(id)}/resend`),
  notificationSettings: () => call<NotificationLogSettings>('GET', 'notifications/settings'),
  saveNotificationSettings: (settings: NotificationLogSettings) =>
    call<NotificationLogSettings>('PUT', 'notifications/settings', settings),
  unreadNotifications: (tablet: string) =>
    call<LoggedNotification[]>('GET', `notifications/unread?tablet=${encodeURIComponent(tablet)}`),
  info: () => call<Info>('GET', 'info'),
  layout: () => call<LayoutData>('GET', 'layout'),
  preferences: (prefs: Preferences) => call<Preferences>('PUT', 'preferences', prefs),
  createScreen: (name: string, size?: { widthDp: number; heightDp: number }, grid?: GridSize) =>
    call<Screen>('POST', 'screens', { name, grid, ...size }),
  importScreen: (file: ScreenFile) => call<Screen>('POST', 'screens/import', file),
  saveScreen: (screen: Screen) =>
    call<Screen>('PUT', `screens/${encodeURIComponent(screen.id)}`, screen),
  uploadPageBackground: (screenId: string, pageId: string, file: File) => {
    const body = new FormData()
    body.append('file', file)
    return call<{ backgroundImage: string }>(
      'POST',
      `screens/${encodeURIComponent(screenId)}/pages/${encodeURIComponent(pageId)}/background`,
      body,
    )
  },
  /** The page's background file, to copy it onto another page. */
  pageBackground: async (screenId: string, pageId: string, token: string): Promise<File> => {
    const screen = encodeURIComponent(screenId)
    const page = encodeURIComponent(pageId)
    const response = await fetch(
      `api/screens/${screen}/pages/${page}/background?v=${encodeURIComponent(token)}`,
    )
    if (!response.ok) throw new ApiError('Could not copy the background image')
    const blob = await response.blob()
    return new File([blob], 'background', { type: blob.type })
  },
  deleteScreen: (id: string) => call<void>('DELETE', `screens/${encodeURIComponent(id)}`),
  themes: () => call<ResolvedTheme[]>('GET', 'themes'),
  saveTheme: (theme: Theme) =>
    call<ResolvedTheme>('PUT', `themes/${encodeURIComponent(theme.id)}`, theme),
  deleteTheme: (id: string) => call<void>('DELETE', `themes/${encodeURIComponent(id)}`),
  players: () => call<PlayerStatus[]>('GET', 'players'),
  pair: (code: string, screenId: string, name?: string) =>
    call<void>('POST', 'pair', { code, screenId, name }),
  adopt: (deviceId: string, screenId: string, name?: string) =>
    call<void>('POST', `players/${encodeURIComponent(deviceId)}/adopt`, { screenId, name }),
  renamePlayer: (deviceId: string, name: string) =>
    call<void>('PATCH', `players/${encodeURIComponent(deviceId)}`, { name }),
  forgetPlayer: (deviceId: string) =>
    call<void>('DELETE', `players/${encodeURIComponent(deviceId)}`),
  esp32Panels: () => call<Esp32PanelStatus[]>('GET', 'esp32-panels'),
  /** Looks for panels on the network, which takes some seconds. */
  findEsp32Panels: () => call<FoundEsp32Panel[]>('GET', 'esp32-panels/found'),
  addEsp32Panel: (address: string, name: string, screenId: string) =>
    call<Esp32PanelStatus>('POST', 'esp32-panels', { address, name, screenId }),
  pairEsp32Panel: (deviceId: string) =>
    call<Esp32PanelStatus>('POST', `esp32-panels/${encodeURIComponent(deviceId)}/pair`),
  typeEsp32PanelCode: (deviceId: string, code: string) =>
    call<Esp32PanelStatus>('POST', `esp32-panels/${encodeURIComponent(deviceId)}/code`, { code }),
  rotateEsp32Panel: (deviceId: string, rotation: number) =>
    call<Esp32PanelStatus>('PUT', `esp32-panels/${encodeURIComponent(deviceId)}/rotation`, { rotation }),
  /** Shows crosses on the panel for somebody to tap. */
  calibrateEsp32Panel: (deviceId: string) =>
    call<Esp32PanelStatus>('POST', `esp32-panels/${encodeURIComponent(deviceId)}/calibration`),
  stopEsp32PanelCalibration: (deviceId: string) =>
    call<Esp32PanelStatus>('POST', `esp32-panels/${encodeURIComponent(deviceId)}/calibration/stop`),
  resetEsp32PanelCalibration: (deviceId: string) =>
    call<Esp32PanelStatus>('DELETE', `esp32-panels/${encodeURIComponent(deviceId)}/calibration`),
  removeEsp32Panel: (deviceId: string) =>
    call<void>('DELETE', `esp32-panels/${encodeURIComponent(deviceId)}`),
  testSentry: (deviceId: string) =>
    call<{ status: string; eventId?: string }>('POST', `players/${encodeURIComponent(deviceId)}/sentry-test`),
  identify: (deviceId: string) =>
    call<void>('POST', `players/${encodeURIComponent(deviceId)}/identify`),
  preview: (deviceId: string, screen: Screen) =>
    call<void>('POST', `players/${encodeURIComponent(deviceId)}/preview`, screen),
  enrollment: (request: EnrollmentRequest) => call<Enrollment>('POST', 'enrollment', request),
  entities: () => call<EntityInfo[]>('GET', 'entities'),
  readings: (request: ReadingsRequest) => call<Readings>('POST', 'readings', request),
  areas: () => call<AreaInfo[]>('GET', 'areas'),
  searchIcons: (query: string) => call<string[]>('GET', `icons?q=${encodeURIComponent(query)}`),
  iconPaths: (names: string[]) =>
    call<Record<string, string>>('GET', `icons/paths?names=${encodeURIComponent(names.join(','))}`),
  assistPipelines: () =>
    call<{ pipelines: { id: string; name: string }[]; preferred_pipeline?: string }>('GET', 'assist/pipelines'),
}
