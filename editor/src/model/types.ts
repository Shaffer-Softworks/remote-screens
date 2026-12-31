// The add-on's layout model (shared/src/main/kotlin/.../Layout.kt) as JSON. Nulls are left out of the JSON.

export interface GridSize {
  cols: number
  rows: number
}

export type TapType = 'default' | 'toggle' | 'card' | 'action' | 'page' | 'url' | 'event' | 'none'

export interface TapAction {
  type: TapType
  service?: string
  data?: Record<string, unknown>
  page?: string
  url?: string
  event?: string
  /** Ask for a second tap before a toggle, an action or an event runs. */
  confirm?: boolean
}

/** How a condition compares an entity (Layout.kt `ConditionOp`). */
export type ConditionOp = 'is' | 'is_not' | 'above' | 'below' | 'on' | 'off' | 'unavailable'

/** A test on an entity; no entityId tests the tile's own entity (a component's bound one). */
export interface Condition {
  entityId?: string
  attribute?: string
  op: ConditionOp
  value?: string
}

/** Shows [text] in place of a text component's own words while [condition] holds (Layout.kt `TextRule`). */
export interface TextRule {
  condition: Condition
  text: string
}

/** The part of a free-form component a colour rule paints (Layout.kt `ColorTarget`). */
export type ColorTarget = 'background' | 'border' | 'color'

/**
 * Lights the tile in [color] while [condition] holds. On a free-form component, [target] says which part it paints
 * (the fill when unset); a tile ignores it.
 */
export interface ColorRule {
  condition: Condition
  color: string
  target?: ColorTarget
}

export interface Tile {
  id: string
  entityId?: string
  kind?: string
  col: number
  row: number
  w: number
  h: number
  full?: boolean
  name?: string
  icon?: string
  color?: string
  borderColor?: string
  tap: TapAction
  hold: TapAction
  options: Record<string, string>
  /** Drawn only while every condition holds. A hidden tile leaves its cells empty. */
  showWhen?: Condition[]
  /** The first rule that holds lights the tile in its colour. */
  colorWhen?: ColorRule[]
}

/** What a new tile is made from: an entity, a kind, or both. `full` asks for the whole page. */
export interface TileSource {
  entityId?: string
  kind?: string
  full?: boolean
}

export interface Page {
  id: string
  title: string
  tiles: Tile[]
  hidden?: boolean
  icon?: string
  /** A free-form page: a tree of components. When set, the grid's tiles are not drawn. */
  root?: Node
  /** Timestamp token of a JPEG or PNG stored by the add-on. Absent keeps the theme page colour. */
  backgroundImage?: string
}

export type NodeType =
  | 'column'
  | 'row'
  | 'box'
  | 'text'
  | 'icon'
  | 'button'
  | 'spacer'
  | 'divider'
  | 'slider'
  | 'image'
  | 'tile'
  | 'clock'
  | 'badge'
  | 'avatar'
  | 'progress'
  | 'graph'
  | 'switch'
  | 'stepper'
  | 'choices'
  | 'flow'
  | 'gauge'
  | 'analog'
  | 'iconbutton'
  | 'keys'
  | 'swatches'
  | 'keypad'
  | 'dial'
  | 'countdown'
  | 'qr'
  | 'markdown'
  | 'tabs'
  | 'timerkeys'
  | 'todolist'
  | 'events'
  | 'mediabar'
  | 'forecast'
  | 'presence'
  | 'led'
  | 'thermostat'
  | 'weather'
  | 'nextevent'

export const CONTAINERS: readonly NodeType[] = ['column', 'row', 'box', 'flow', 'tabs']

/** `wrap`, `fill`, `dp:N` or `weight:N`, as in Compose. */
export type SizeSpec = string

export interface NodeSize {
  width: SizeSpec
  height: SizeSpec
}

export interface NodeStyle {
  padding: number
  background?: string
  corner: number
  /** An outline this many dp wide; absent or 0 for none. */
  border?: number
  borderColor?: string
  /** One side's padding in dp; absent for `padding`. */
  paddingStart?: number
  paddingTop?: number
  paddingEnd?: number
  paddingBottom?: number
}

export const PADDING_SIDES = ['paddingStart', 'paddingTop', 'paddingEnd', 'paddingBottom'] as const
export type PaddingSide = (typeof PADDING_SIDES)[number]

export type BindFormat = 'state' | 'value' | 'name' | 'attribute'

export interface NodeBinding {
  entityId: string
  format: BindFormat
  attribute?: string
  prefix: string
  suffix: string
}

/** One component of a free-form page (shared/.../Layout.kt `Node`). */
export interface Node {
  id: string
  type: NodeType
  children: Node[]
  props: Record<string, string>
  size: NodeSize
  style: NodeStyle
  bind?: NodeBinding
  tap?: TapAction
  hold?: TapAction
  tile?: Tile
  hidden?: boolean
  /** Drawn only while every condition holds. */
  showWhen?: Condition[]
  /** For each part, the first rule that holds paints it; otherwise it keeps its own colour. */
  colorWhen?: ColorRule[]
  /** A text component's words: the first rule that holds says its text; otherwise its usual text. */
  textWhen?: TextRule[]
}

export interface ScreenSettings {
  brightness: number
  darkMode: boolean
  standbyMinutes: number
  standbyBrightness: number
  standbyScreenOff?: boolean
  wakeOnProximity?: boolean
  wakeOnFace?: boolean
  nightStart?: string
  nightEnd?: string
  nightBrightness: number
  nightDark: boolean
  backToHomeSeconds: number
  swipe: boolean
  orientation: number
  /** Theme id, built-in or custom; absent is `rpi`. */
  theme?: string
  /** The theme worn while dark; absent is `rpi`. */
  darkTheme?: string
  /** Lock task on enrolled tablets, screen pinning on others. */
  kiosk?: boolean
  /** 4 to 8 digits that unlock the kiosk on the tablet. */
  kioskPin?: string | null
  /** Tablets report their sensors and diagnostics to Home Assistant; absent is on. */
  reportTelemetry?: boolean
  /** Tablets also report their location; absent is off. */
  shareLocation?: boolean
  /** The tablet listens for a wake word and runs Home Assistant Assist. Absent is off. */
  assist?: boolean
  /** Bundled wake word id. Absent is okay_nabu. */
  assistWakeWord?: string
  /** Assist pipeline id. Absent uses Home Assistant's preferred pipeline. */
  assistPipeline?: string
  /** Photos after standby. Absent is off. */
  screensaver?: ScreensaverSettings
}

/** Photos, clock, and an optional weather chip. The Immich key stays in the screen file. */
export interface ScreensaverSettings {
  enabled: boolean
  /** Minutes before the screen turns off. 0 keeps the screensaver up. */
  minutes: number
  /** `ha` or `immich`. */
  source: string
  mediaId?: string
  immichUrl?: string
  immichApiKey?: string
  /** Album name. Blank is the whole library. */
  immichAlbum?: string
  seconds: number
  weatherEntity?: string
}

/** A custom theme as stored: hex colours laid over a built-in [base]. */
export interface Theme {
  id: string
  name: string
  base: string
  roles: Record<string, string>
  pastels: Record<string, string>
}

/** A theme as `GET /themes` serves it: every role and pastel resolved to hex. */
export interface ResolvedTheme {
  id: string
  name: string
  base: string
  builtin: boolean
  /** Whether its page is dark, so previews and the map pick a matching style. */
  dark: boolean
  roles: Record<string, string>
  pastels: Record<string, string>
  /** The custom theme's own overrides; empty for built-ins. */
  overrides: { roles: Record<string, string>; pastels: Record<string, string> }
  /** How it draws cards and panels; absent or null for the plain RPI cards. */
  panels?: PanelStyle | null
}

/** Sizes in dp, and the keys of the roles that fill a chosen tab or option and ink it. */
export interface PanelStyle {
  corner: number
  border: number
  fill: string
  fillInk: string
}

export interface TopBar {
  show: boolean
  clock: boolean
  /** The date beside the time; absent is shown. */
  date?: boolean
  temperatureEntity?: string
  people: boolean
  /** The tablet's Wi‑Fi signal; absent is off. */
  wifi?: boolean
  /** The tablet's battery level; absent is off. */
  battery?: boolean
  /** dp; absent is the default. */
  height?: number
  /** The clock block's share of the width in percent; absent is the default. */
  clockWidth?: number
  /** Theme role or pastel key; absent is the theme's header colour. */
  background?: string
  clockBackground?: string
  /**
   * The notification bell and unread count on tablets with the shade, or the pull tab where there is no bell; absent
   * is shown. False shows neither, with or without the bar.
   */
  notifications?: boolean
  /** Retired: folded into `notifications` when the screen is opened. */
  tabWhenHidden?: boolean
}

export type NavLabels = 'both' | 'icons' | 'text'
export type NavLayout = 'spread' | 'center' | 'fill'
export type NavPosition = 'bottom' | 'left'

export interface NavBar {
  /**
   * Absent is shown. Hidden with the drawer off is a screen with no navigation; Settings is then a
   * long press on the top bar.
   */
  show?: boolean
  /** Absent is the bottom. Left is a column of icons over names; a narrow device draws it at the bottom. */
  position?: NavPosition
  /** dp; absent is the default, smaller on a narrow device. For the bottom only, as is [layout]. */
  height?: number
  labels?: NavLabels
  layout?: NavLayout
  background?: string
  line?: string
  active?: string
  /** The icon and name on [active]; for the bottom only, as the left bar has no fill. */
  activeInk?: string
}

export type DrawerStyle = 'off' | 'modal'
export type DrawerSide = 'start' | 'end'

/** Native Material 3 navigation drawer that slides over the page. */
export interface Drawer {
  /** Absent is off. */
  style?: DrawerStyle
  /** Absent is the start (left). */
  side?: DrawerSide
  /** dp; absent is the default modal drawer width. */
  width?: number
  background?: string
  active?: string
}

export interface Screen {
  id: string
  name: string
  grid: GridSize
  pages: Page[]
  homePage: string
  settings: ScreenSettings
  topBar: TopBar
  /** Absent in screens saved before the bottom bar had settings; the editor fills it in when it opens one. */
  navBar?: NavBar
  /** Absent in screens saved before the drawer; the editor fills it in when it opens one. */
  drawer?: Drawer
  /** The size the editor draws the screen at until a tablet shows it. */
  designSize?: DeviceSize
  /** Pages the tablet opens by itself. */
  pageRules?: PageRules
}

/** Pages the tablet opens by itself (Layout.kt `PageRules`). */
export interface PageRules {
  /** The page shown on waking from standby or the screensaver; absent stays where it was. */
  wakePage?: string
  /** The home page by time of day: each is home from its time until the next. */
  homeSchedule?: HomeAt[]
}

/** [page] is home from [at], `HH:MM`. */
export interface HomeAt {
  at: string
  page: string
}

export interface DeviceSize {
  widthDp: number
  heightDp: number
}

export interface SentrySettings {
  enabled: boolean
  dsn: string
  environment: string
  anrEnabled: boolean
}

export interface Preferences {
  language?: string
  clock24h?: boolean
  sentry?: SentrySettings
  /** Editor will not show the install-integration reminder when true. */
  integrationReminderDismissed?: boolean
}

export interface LayoutData {
  schemaVersion: number
  screens: Screen[]
  preferences: Preferences
  themes?: Theme[]
}

/** Optional sensor groups, matching shared/DeviceTelemetry.kt and the HA integration. */
export interface DeviceTelemetry {
  hardware?: string[] | null
  battery?: {
    health?: string | null
    temperatureC?: number | null
    voltageMv?: number | null
    currentMa?: number | null
    chargerType?: string | null
    cycles?: number | null
  } | null
  network?: {
    ssid?: string | null
    bssid?: string | null
    ipAddress?: string | null
    linkSpeedMbps?: number | null
    frequencyMhz?: number | null
    rssiDbm?: number | null
  } | null
  system?: {
    storageFreeBytes?: number | null
    storageTotalBytes?: number | null
    memoryAvailableBytes?: number | null
    memoryTotalBytes?: number | null
    uptimeSeconds?: number | null
    osVersion?: string | null
    securityPatch?: string | null
    appVersionName?: string | null
    manufacturer?: string | null
    model?: string | null
  } | null
  environment?: {
    illuminanceLux?: number | null
    pressureHpa?: number | null
    temperatureC?: number | null
    humidityPercent?: number | null
    isNear?: boolean | null
  } | null
  motion?: {
    isMoving?: boolean | null
    orientation?: string | null
    lastMotionAt?: number | null
  } | null
  location?: {
    latitude: number
    longitude: number
    accuracyM?: number | null
    altitudeM?: number | null
    fixedAt: number
  } | null
  permissions?: Record<string, boolean | null> | null
}

export interface PlayerStatus {
  deviceId: string
  name: string
  screenId?: string
  online: boolean
  pairingCode?: string
  widthDp: number
  heightDp: number
  appVersion: number
  lastSeen: number
  awake: boolean
  page: number
  battery?: number
  /** `off`, `pinned` or `locked`. */
  kiosk?: string
  charging?: boolean
  /** Wi‑Fi signal level 0–4. */
  wifi?: number
  /** Sensors and diagnostics, absent until a compatible player reports them. */
  telemetry?: DeviceTelemetry | null
  /** Epoch milliseconds of the last sensor report. */
  telemetryAt?: number
  /** A small panel, not a tablet with the app. See `panelSupport.ts`. */
  panel?: boolean
  /** Whether rows and columns scroll on this panel. Older firmware shows only what fits. */
  panelScroll?: boolean
  /** Whether this panel reports its Wi-Fi signal. Older firmware leaves it out of the top bar. */
  panelSignal?: boolean
}

/** Asks for a QR enrollment code. The Wi-Fi password only goes into the code. */
export interface EnrollmentRequest {
  wifiSsid?: string
  wifiPassword?: string
  wifiSecurity?: 'WPA' | 'WEP' | 'NONE'
  host?: string
}

export interface Enrollment {
  /** The JSON a factory-reset tablet scans. */
  provisioning: string
  downloadUrl: string
  /** Epoch milliseconds. */
  expiresAt: number
}

export interface EntityInfo {
  entityId: string
  name: string
  state: string
  domain: string
  area?: string
  icon?: string
  unit?: string
  /** `#RRGGBB` from the entity's rgb_color, when Home Assistant sends one. */
  rgb?: string
}

export interface AreaInfo {
  id: string
  name: string
}

export interface Info {
  version: string
  demo: boolean
  connected: boolean
  language: string
  haVersion: string
  locationName: string
  /** The player app version the add-on hands out; absent when it has none. */
  playerApp?: string
  /** True when Home Assistant has loaded the Remote Screens integration (always true in demo). */
  integrationInstalled?: boolean
  /** True where the add-on has the bridge that draws for ESP32 panels. */
  esp32Panels?: boolean
  /** What a small panel can draw. */
  panelSupport?: PanelSupport
}

/** The add-on's `PanelSupport`. */
export interface PanelSupport {
  components: string[]
  tileKinds: string[]
  tileDomains: string[]
  /** With one of these on, a tile is not drawn. */
  tileOptions: string[]
  /** Properties of a component that are dropped. */
  droppedProps: string[]
  /** The kinds and domains whose card a panel cannot show. */
  kindsWithoutCard: string[]
  /** How many tiles of a grid page are drawn. */
  maxTiles: number
}

export function domainOf(tile: Pick<Tile, 'entityId'>): string | undefined {
  const domain = tile.entityId?.split('.')[0]
  return domain || undefined
}

export function kindOf(tile: Pick<Tile, 'entityId' | 'kind'>): string {
  return tile.kind ?? domainOf(tile) ?? 'empty'
}
