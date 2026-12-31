<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { api } from '../api'
import { MIN_BAR_HEIGHT, MODAL_DRAWER, NARROW, navBar as defaultNavBar, TOP_BAR } from '../model/grid'
import { BACKGROUND_SWATCHES, DEFAULT_THEME, INK_SWATCHES, themes } from '../model/palette'
import type { Drawer, DrawerSide, DrawerStyle, NavBar, NavPosition, Screen, ScreensaverSettings } from '../model/types'
import { isForPanelsOnly, isOnPanel, wifiNote } from '../model/panelSupport'
import { state } from '../store'
import ColorSwatches from './ColorSwatches.vue'
import PageRulesFields from './PageRulesFields.vue'
import PanelRotation from './PanelRotation.vue'

const props = defineProps<{ screen: Screen; deviceWidth?: number }>()

/** Without a tablet to show it, what only a tablet does is left out. The values stay in the screen. */
const panelsOnly = computed(() => isForPanelsOnly(props.screen.id))
const signalNote = computed(() => (props.screen.topBar.wifi ? wifiNote(props.screen.id) : undefined))
const onPanel = computed(() => isOnPanel(props.screen.id))

const assistWakeWords = [
  { id: 'okay_nabu', label: 'Okay Nabu' },
  { id: 'hey_jarvis', label: 'Hey Jarvis' },
  { id: 'hey_mycroft', label: 'Hey Mycroft' },
  { id: 'alexa', label: 'Alexa' },
]
const assistPipelines = ref<{ id: string; name: string }[]>([])

onMounted(async () => {
  try {
    assistPipelines.value = (await api.assistPipelines()).pipelines
  } catch {
    assistPipelines.value = []
  }
})

function setAssistPipeline(value: string): void {
  if (value) props.screen.settings.assistPipeline = value
  else delete props.screen.settings.assistPipeline
}

if (!props.screen.navBar) props.screen.navBar = {}
const nav = computed<NavBar>(() => props.screen.navBar!)
if (!props.screen.drawer) props.screen.drawer = {}
const drawer = computed<Drawer>(() => props.screen.drawer!)
const hasDrawer = computed(() => drawer.value.style === 'modal')
const noNavigation = computed(() => !hasDrawer.value && nav.value.show === false)

/** Hidden with the drawer off, the screen has no navigation; a long press on the top bar opens Settings. */
const navShown = computed({
  get: () => nav.value.show !== false,
  set: (on: boolean) => {
    if (on) delete nav.value.show
    else nav.value.show = false
  },
})

const isLeft = computed(() => nav.value.position === 'left')
/** A left bar on a device too narrow for it, which draws it at the bottom with the bottom bar's settings. */
const isLeftTooNarrow = computed(() => isLeft.value && (props.deviceWidth ?? NARROW) < NARROW)

/** The bottom is the default, so it is stored as nothing. */
function setNavPosition(position: NavPosition): void {
  if (position === 'bottom') delete nav.value.position
  else nav.value.position = position
}

/** Start a newly enabled drawer at its default width. */
function setDrawerStyle(style: DrawerStyle): void {
  const target = drawer.value
  delete target.width
  if (style === 'off') {
    delete target.style
    delete nav.value.show
  } else {
    target.style = style
  }
}

/** An optional number that is absent for Auto: the checkbox clears it, or sets it to [fallback] to start from. */
function auto<T extends object>(target: () => T, key: keyof T & string, fallback: () => number) {
  return computed({
    get: () => (target() as Record<string, unknown>)[key] === undefined,
    set: (on: boolean) => {
      const bar = target() as Record<string, unknown>
      if (on) delete bar[key]
      else bar[key] = fallback()
    },
  })
}

const topAuto = auto(
  () => props.screen.topBar,
  'height',
  () => TOP_BAR,
)
const clockAuto = auto(
  () => props.screen.topBar,
  'clockWidth',
  () => 42,
)
const navAuto = auto(
  () => nav.value,
  'height',
  () => defaultNavBar(props.deviceWidth ?? 1280),
)
const drawerWidthAuto = auto(
  () => drawer.value,
  'width',
  () => MODAL_DRAWER,
)

/** What the Notifications switch shows on this screen, with the top bar on or off. */
const notificationsNote = computed(() => {
  const topBar = props.screen.topBar
  if (topBar.notifications === false) {
    return 'No notification bell or tab on this screen. Banners and alerts still show, and a swipe down from the top edge still opens the list.'
  }
  return topBar.show ? 'The bell in the top bar.' : 'A pull tab at the top right, in place of the bell.'
})

const temperatures = computed(() =>
  state.entities.filter(
    e => (e.domain === 'sensor' && /°|K$/.test(e.unit ?? '')) || e.domain === 'weather',
  ),
)

const night = computed({
  get: () => props.screen.settings.nightStart != null,
  set: on => {
    const settings = props.screen.settings
    if (on) {
      settings.nightStart = settings.nightStart ?? '22:00'
      settings.nightEnd = settings.nightEnd ?? '07:00'
    } else {
      delete settings.nightStart
      delete settings.nightEnd
    }
  },
})

function num(e: Event, min: number, max: number): number {
  const value = Number((e.target as HTMLInputElement).value)
  return Math.min(Math.max(Number.isFinite(value) ? Math.round(value) : min, min), max)
}

function screensaverSettings(): ScreensaverSettings {
  if (!props.screen.settings.screensaver) {
    props.screen.settings.screensaver = {
      enabled: false,
      minutes: 30,
      source: 'ha',
      seconds: 20,
    }
  }

  return props.screen.settings.screensaver
}

/** The kiosk PIN typed in, or null when empty or not 4 to 8 digits (the add-on drops those too). */
function pin(e: Event): string | null {
  const value = (e.target as HTMLInputElement).value.trim()
  return /^\d{4,8}$/.test(value) ? value : null
}
</script>

<template>
  <div class="panel">
    <p v-if="panelsOnly" class="note muted">
      Only ESP32 panels show this screen, so settings that need a tablet are hidden. They are kept, and
      are back when a tablet shows it.
    </p>
    <h3>Top bar</h3>
    <label class="check"
      ><input v-model="screen.topBar.show" type="checkbox" /> Show the top bar</label
    >
    <template v-if="screen.topBar.show">
      <label class="check"><input v-model="topAuto" type="checkbox" /> Default height</label>
      <label v-if="!topAuto" class="field">
        Height {{ screen.topBar.height }} dp
        <input
          v-model.number="screen.topBar.height"
          v-range
          type="range"
          :min="MIN_BAR_HEIGHT"
          max="120"
          step="2"
        />
      </label>
      <label class="check"><input v-model="screen.topBar.clock" type="checkbox" /> Clock</label>
      <template v-if="screen.topBar.clock">
        <label class="check sub">
          <input
            :checked="screen.topBar.date !== false"
            type="checkbox"
            @change="screen.topBar.date = ($event.target as HTMLInputElement).checked"
          />
          Date (on screens 600 dp wide or more)
        </label>
        <label class="check sub"
          ><input v-model="clockAuto" type="checkbox" /> Default clock width</label
        >
        <label v-if="!clockAuto" class="field sub">
          Clock width {{ screen.topBar.clockWidth }}% of the screen
          <input v-model.number="screen.topBar.clockWidth" v-range type="range" min="15" max="60" />
        </label>
      </template>
      <label class="check"
        ><input v-model="screen.topBar.people" type="checkbox" /> People at home</label
      >
      <label class="check">
        <input
          :checked="!!screen.topBar.wifi"
          type="checkbox"
          @change="screen.topBar.wifi = ($event.target as HTMLInputElement).checked"
        />
        Wi‑Fi signal
      </label>
      <p v-if="signalNote" class="note muted sub">{{ signalNote }}</p>
      <label v-if="!panelsOnly" class="check">
        <input
          :checked="!!screen.topBar.battery"
          type="checkbox"
          @change="screen.topBar.battery = ($event.target as HTMLInputElement).checked"
        />
        Battery
      </label>
      <label class="field">
        Temperature
        <select
          :value="screen.topBar.temperatureEntity ?? ''"
          @change="
            screen.topBar.temperatureEntity =
              ($event.target as HTMLSelectElement).value || undefined
          "
        >
          <option value="">None</option>
          <option v-for="e in temperatures" :key="e.entityId" :value="e.entityId">
            {{ e.name }}
          </option>
        </select>
      </label>
      <div class="field">
        Background
        <ColorSwatches
          v-model="screen.topBar.background"
          :keys="BACKGROUND_SWATCHES"
          clear-title="The theme's"
        />
      </div>
      <div v-if="screen.topBar.clock" class="field">
        Clock background
        <ColorSwatches
          v-model="screen.topBar.clockBackground"
          :keys="BACKGROUND_SWATCHES"
          clear-title="The theme's"
        />
      </div>
    </template>
    <template v-if="!panelsOnly">
      <label class="check">
        <input
          :checked="screen.topBar.notifications !== false"
          type="checkbox"
          @change="screen.topBar.notifications = ($event.target as HTMLInputElement).checked"
        />
        Notifications
      </label>
      <p class="note muted">{{ notificationsNote }}</p>
    </template>

    <h3>Navigation bar</h3>
    <label class="check"><input v-model="navShown" type="checkbox" /> Show the navigation bar</label>
    <p v-if="noNavigation && panelsOnly" class="note muted">
      No navigation: pages change only by page buttons you put on them.
    </p>
    <p v-else-if="noNavigation" class="note muted">
      No navigation: pages change by swiping or by page buttons you put on them. A long press on the
      top bar opens Settings, or on the page's top-left corner when the top bar is hidden.
    </p>
    <template v-if="navShown">
      <label class="field">
        Position
        <select
          :value="nav.position ?? 'bottom'"
          @change="setNavPosition(($event.target as HTMLSelectElement).value as NavPosition)"
        >
          <option value="bottom">Bottom</option>
          <option value="left">Left</option>
        </select>
      </label>
      <p v-if="isLeftTooNarrow" class="note muted">
        This device is under 600 dp wide, so it shows the bar at the bottom.
      </p>
      <label v-if="!isLeft" class="check"
        ><input v-model="navAuto" type="checkbox" /> Default height</label
      >
      <label v-if="!isLeft && !navAuto" class="field">
        Height {{ nav.height }} dp
        <input
          v-model.number="nav.height"
          v-range
          type="range"
          :min="MIN_BAR_HEIGHT"
          max="160"
          step="2"
        />
      </label>
      <label class="field">
        Buttons show
        <select
          :value="nav.labels ?? 'both'"
          @change="nav.labels = ($event.target as HTMLSelectElement).value as NavBar['labels']"
        >
          <option value="both">Icons and names</option>
          <option value="icons">Icons only</option>
          <option value="text">Names only</option>
        </select>
      </label>
      <label v-if="!isLeft" class="field">
        Layout
        <select
          :value="nav.layout ?? 'spread'"
          @change="nav.layout = ($event.target as HTMLSelectElement).value as NavBar['layout']"
        >
          <option value="spread">Spread out</option>
          <option value="center">Centred</option>
          <option value="fill">Fill the width</option>
        </select>
      </label>
      <div class="field">
        Background
        <ColorSwatches
          v-model="nav.background"
          :keys="BACKGROUND_SWATCHES"
          clear-title="The theme's"
        />
      </div>
      <div class="field">
        Line
        <ColorSwatches v-model="nav.line" :keys="INK_SWATCHES" clear-title="The theme's" />
      </div>
      <div class="field">
        Current page
        <ColorSwatches v-model="nav.active" :keys="BACKGROUND_SWATCHES" clear-title="The theme's" />
      </div>
      <div v-if="!isLeft" class="field">
        Current page icon and name
        <ColorSwatches v-model="nav.activeInk" :keys="INK_SWATCHES" clear-title="The theme's" />
      </div>
    </template>

    <template v-if="!panelsOnly">
      <h3>Navigation drawer</h3>
      <label class="field">
        Style
        <select
          :value="drawer.style ?? 'off'"
          @change="setDrawerStyle(($event.target as HTMLSelectElement).value as DrawerStyle)"
        >
          <option value="off">None</option>
          <option value="modal">Menu that slides over the page</option>
        </select>
      </label>
      <template v-if="hasDrawer">
        <p v-if="drawer.style === 'modal'" class="note muted">
          The menu key in the top bar opens it, or a key in the page's top corner when the top bar is
          hidden. Click the key in the preview to see it open.
        </p>
        <label class="field">
          Side
          <select
            :value="drawer.side ?? 'start'"
            @change="drawer.side = ($event.target as HTMLSelectElement).value as DrawerSide"
          >
            <option value="start">Left</option>
            <option value="end">Right</option>
          </select>
        </label>
        <label class="check"><input v-model="drawerWidthAuto" type="checkbox" /> Default width</label>
        <label v-if="!drawerWidthAuto" class="field">
          Width {{ drawer.width }} dp
          <input
            v-model.number="drawer.width"
            v-range
            type="range"
            min="200"
            max="480"
            step="2"
          />
        </label>
        <div class="field">
          Background
          <ColorSwatches
            v-model="drawer.background"
            :keys="BACKGROUND_SWATCHES"
            clear-title="The theme's"
          />
        </div>
        <div class="field">
          Current page
          <ColorSwatches
            v-model="drawer.active"
            :keys="BACKGROUND_SWATCHES"
            clear-title="The theme's"
          />
        </div>
      </template>
    </template>

    <h3>Display</h3>
    <label class="field">
      Brightness {{ screen.settings.brightness }}%
      <input v-model.number="screen.settings.brightness" v-range type="range" min="1" max="100" />
    </label>
    <label class="field">
      Theme
      <select
        :value="screen.settings.theme ?? DEFAULT_THEME"
        @change="screen.settings.theme = ($event.target as HTMLSelectElement).value"
      >
        <option v-for="theme in themes" :key="theme.id" :value="theme.id">{{ theme.name }}</option>
      </select>
    </label>
    <label class="field">
      Dark theme (in dark mode and at night)
      <select
        :value="screen.settings.darkTheme ?? DEFAULT_THEME"
        @change="screen.settings.darkTheme = ($event.target as HTMLSelectElement).value"
      >
        <option v-for="theme in themes" :key="theme.id" :value="theme.id">{{ theme.name }}</option>
      </select>
    </label>
    <label class="check"
      ><input v-model="screen.settings.darkMode" type="checkbox" /> Dark mode</label
    >
    <PanelRotation :key="screen.id" :screen-id="screen.id" />
    <template v-if="!panelsOnly">
      <label class="field">
        Orientation
        <select v-model.number="screen.settings.orientation">
          <option :value="0">Follow the tablet</option>
          <option :value="1">Portrait</option>
          <option :value="2">Landscape</option>
        </select>
      </label>
      <label class="field">
        Back to the home page after (seconds, 0 is never)
        <input
          :value="screen.settings.backToHomeSeconds"
          type="number"
          min="0"
          max="3600"
          @change="screen.settings.backToHomeSeconds = num($event, 0, 3600)"
        />
      </label>
      <PageRulesFields :screen="screen" />
    </template>

    <h3>Standby</h3>
    <label class="field">
      {{
        !panelsOnly && screensaverSettings().enabled
          ? 'Show the screensaver after (minutes, 0 is never)'
          : 'Dim after (minutes, 0 is never)'
      }}
      <input
        :value="screen.settings.standbyMinutes"
        type="number"
        min="0"
        max="240"
        @change="screen.settings.standbyMinutes = num($event, 0, 240)"
      />
    </label>
    <template v-if="!panelsOnly">
      <label class="check">
        <input
          :checked="screensaverSettings().enabled"
          type="checkbox"
          @change="screensaverSettings().enabled = ($event.target as HTMLInputElement).checked"
        />
        Screensaver
      </label>
      <template v-if="screensaverSettings().enabled">
        <p class="note muted">
          Photos start when the standby time runs out. The clock stays on the picture. The screen turns
          off after the screensaver time, unless that time is 0.
        </p>
        <label class="field">
          Turn the screen off after (minutes, 0 is never)
          <input
            :value="screensaverSettings().minutes"
            type="number"
            min="0"
            max="240"
            @change="screensaverSettings().minutes = num($event, 0, 240)"
          />
        </label>
        <label class="field">
          Photos
          <select
            :value="screensaverSettings().source"
            @change="screensaverSettings().source = ($event.target as HTMLSelectElement).value"
          >
            <option value="ha">Home Assistant media</option>
            <option value="immich">Immich</option>
          </select>
        </label>
        <label v-if="screensaverSettings().source !== 'immich'" class="field">
          Media folder
          <input
            :value="screensaverSettings().mediaId ?? ''"
            type="text"
            placeholder="media-source://media_source/local/Photos"
            @change="screensaverSettings().mediaId = ($event.target as HTMLInputElement).value"
          />
        </label>
        <template v-else>
          <label class="field">
            Immich address
            <input
              :value="screensaverSettings().immichUrl ?? ''"
              type="text"
              placeholder="http://immich.local:2283"
              @change="screensaverSettings().immichUrl = ($event.target as HTMLInputElement).value"
            />
          </label>
          <label class="field">
            Immich API key
            <input
              :value="screensaverSettings().immichApiKey ?? ''"
              type="password"
              autocomplete="off"
              @change="screensaverSettings().immichApiKey = ($event.target as HTMLInputElement).value"
            />
          </label>
          <p class="note muted">
            The key is saved with this screen and is not sent to the tablet or published in Home Assistant.
            A blank album uses the whole library.
          </p>
          <label class="field">
            Album
            <input
              :value="screensaverSettings().immichAlbum ?? ''"
              type="text"
              @change="screensaverSettings().immichAlbum = ($event.target as HTMLInputElement).value"
            />
          </label>
        </template>
        <label class="field">
          Seconds on each photo
          <input
            :value="screensaverSettings().seconds"
            type="number"
            min="5"
            max="120"
            @change="screensaverSettings().seconds = num($event, 5, 120)"
          />
        </label>
        <label class="field">
          Weather entity
          <input
            :value="screensaverSettings().weatherEntity ?? ''"
            type="text"
            placeholder="weather.home"
            @change="screensaverSettings().weatherEntity = ($event.target as HTMLInputElement).value"
          />
        </label>
        <p class="note muted">Leave the weather entity blank to hide the weather chip.</p>
      </template>
    </template>
    <label class="field">
      Standby brightness {{ screen.settings.standbyBrightness }}%
      <input
        v-model.number="screen.settings.standbyBrightness"
        v-range
        type="range"
        min="0"
        max="100"
      />
    </label>
    <label class="check"
      ><input v-model="screen.settings.standbyScreenOff" type="checkbox" /> Turn the screen off in
      standby</label
    >
    <p v-if="screen.settings.standbyScreenOff && !panelsOnly" class="note muted">
      The tablet asks once to let Remote Screens lock it (Settings on the tablet). A touch can't
      wake a screen that is off: use the power button or the Wake action in Home Assistant.
    </p>
    <template v-if="!panelsOnly">
      <label class="check"
        ><input v-model="screen.settings.wakeOnProximity" type="checkbox" /> Wake on proximity</label
      >
      <p class="note muted">
        Uses the tablet's proximity sensor when it has one (often only a few centimetres). Ignored if
        there is no sensor. For someone walking into the room, use a motion or occupancy sensor in
        Home Assistant with the Wake action.
      </p>
      <label class="check"
        ><input v-model="screen.settings.wakeOnFace" type="checkbox" /> Wake on face</label
      >
      <p class="note muted">
        Uses the front camera and on-device face detection while the screen is in standby. The tablet
        asks for camera permission; Android shows its privacy indicator while the camera runs. Needs a
        front camera and is skipped on low-RAM tablets. When this is on and in use, standby keeps a
        black screen instead of turning the panel fully off. Can be used together with proximity.
      </p>
      <label class="check"><input v-model="screen.settings.assist" type="checkbox" /> Assist</label>
      <p class="note muted">
        The tablet listens for a wake word on the device. After the phrase, Home Assistant transcribes
        the command and speaks the reply. The microphone stays on the tablet until the wake word.
      </p>
      <template v-if="screen.settings.assist">
        <label class="field">
          Wake word
          <select
            :value="screen.settings.assistWakeWord || 'okay_nabu'"
            @change="screen.settings.assistWakeWord = ($event.target as HTMLSelectElement).value"
          >
            <option v-for="word in assistWakeWords" :key="word.id" :value="word.id">{{ word.label }}</option>
          </select>
        </label>
        <label class="field">
          Pipeline
          <select
            :value="screen.settings.assistPipeline || ''"
            @change="setAssistPipeline(($event.target as HTMLSelectElement).value)"
          >
            <option value="">Preferred</option>
            <option v-for="pipeline in assistPipelines" :key="pipeline.id" :value="pipeline.id">
              {{ pipeline.name }}
            </option>
          </select>
        </label>
      </template>

      <h3>Tablet sensors</h3>
      <label class="check">
        <input
          :checked="screen.settings.reportTelemetry !== false"
          type="checkbox"
          @change="screen.settings.reportTelemetry = ($event.target as HTMLInputElement).checked"
        />
        Report tablet sensors to Home Assistant
      </label>
      <p class="note muted">
        Each tablet becomes its own device in Home Assistant, with battery, Wi‑Fi, storage and memory
        diagnostics, and light, pressure, temperature, humidity, proximity and motion when it has
        those sensors.
      </p>
      <label class="check">
        <input
          :checked="!!screen.settings.shareLocation"
          :disabled="screen.settings.reportTelemetry === false"
          type="checkbox"
          @change="screen.settings.shareLocation = ($event.target as HTMLInputElement).checked"
        />
        Share tablet location
      </label>
      <p class="note muted">
        Adds a device tracker for each tablet. The tablet asks for location permission, and reports a
        new position at most every 5 minutes, after moving 50 m.
      </p>
    </template>

    <h3>Night</h3>
    <label class="check"><input v-model="night" type="checkbox" /> Night mode</label>
    <template v-if="night">
      <div class="row">
        <label class="field grow"
          >From<input v-model="screen.settings.nightStart" type="time"
        /></label>
        <label class="field grow"
          >Until<input v-model="screen.settings.nightEnd" type="time"
        /></label>
      </div>
      <label class="field">
        Night brightness {{ screen.settings.nightBrightness }}%
        <input
          v-model.number="screen.settings.nightBrightness"
          v-range
          type="range"
          min="0"
          max="100"
        />
      </label>
      <p v-if="onPanel" class="note muted">
        A panel with a backlight that cannot dim, such as the Waveshare 7 inch, stays at full
        brightness at night. It still goes dark in standby when standby brightness is 0.
      </p>
      <label class="check"
        ><input v-model="screen.settings.nightDark" type="checkbox" /> Dark at night</label
      >
    </template>

    <template v-if="!panelsOnly">
      <h3>Kiosk</h3>
      <label class="check"
        ><input v-model="screen.settings.kiosk" type="checkbox" /> Lock the tablet to this
        screen</label
      >
      <template v-if="screen.settings.kiosk">
        <label class="field">
          PIN to unlock on the tablet (4 to 8 digits, empty unlocks only from here or Home Assistant)
          <input
            :value="screen.settings.kioskPin ?? ''"
            type="password"
            inputmode="numeric"
            autocomplete="off"
            maxlength="8"
            @change="screen.settings.kioskPin = pin($event)"
          />
        </label>
        <p class="note muted">
          Enrolled tablets (Players, Enroll a tablet) can't be left at all. Others use screen pinning,
          which holding Back and Overview undoes.
        </p>
      </template>
    </template>
    <p class="muted note">
      Home Assistant can change these too, with the Remote Screens integration's entities.
    </p>
  </div>
</template>

<style scoped>
.panel {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

h3 {
  margin-top: 6px;
}

.sub {
  margin-left: 22px;
}

.note {
  font-size: 12px;
  margin: 0;
}
</style>
