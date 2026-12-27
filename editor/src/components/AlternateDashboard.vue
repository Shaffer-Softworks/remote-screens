<script setup lang="ts">
import { ref } from 'vue'
import { playerReleaseUrl } from '../model/playerRelease'
import type { Screen } from '../model/types'
import { playersOf, state } from '../store'
import AdbPanel from './AdbPanel.vue'
import BootAnimationPanel from './BootAnimationPanel.vue'
import CrashReportingPanel from './CrashReportingPanel.vue'
import DashboardLayoutSwitch from './DashboardLayoutSwitch.vue'
import DeviceInfoDialog from './DeviceInfoDialog.vue'
import EnrollTabletPanel from './EnrollTabletPanel.vue'
import Esp32PanelsDialog from './Esp32PanelsDialog.vue'
import IntegrationInstallPanel from './IntegrationInstallPanel.vue'
import IntegrationReminderDialog from './IntegrationReminderDialog.vue'
import IntercomDesk from './IntercomDesk.vue'
import MdiIcon from './MdiIcon.vue'
import NotificationComposer from './NotificationComposer.vue'
import ScreenPreview from './ScreenPreview.vue'
import ThemesView from './ThemesView.vue'
import { useScreenDashboard } from './useScreenDashboard'
import brandIcon from '../../../addon/icon.png'
import './dashboard.css'

const emit = defineEmits<{ edit: [screen: Screen] }>()
const themesView = ref<{ isDirty: boolean } | null>(null)
const fileInput = ref<HTMLInputElement | null>(null)

const SHAFFER_SOFTWORKS_URL = 'https://shaffersoftworks.tech/'
const GITHUB_URL = 'https://github.com/Shaffer-Softworks/remote-screens'
const copyrightYear = new Date().getFullYear()

type Section = 'screens' | 'themes' | 'settings'
const section = ref<Section>('screens')

const {
  themesOpened,
  confirmLeaveThemes,
  showThemes,
  screens,
  waiting,
  adopted,
  adoptedTablets,
  infoDeviceId,
  screenMenu,
  creating,
  enrolling,
  esp32PanelsOpen,
  intercomOpen,
  adbOpen,
  notificationTargets,
  notifyTablet,
  reminderOpen,
  closeIntegrationReminder,
  newName,
  newSize,
  customW,
  customH,
  customDpi,
  sizeChoices,
  custom,
  create,
  remove,
  chooseFile,
  importChosen,
  duplicate,
  exportScreen,
  assign,
  adopt,
  move,
  rename,
  identify,
  forget,
  menu,
  screenName,
  status,
  DENSITIES,
} = useScreenDashboard(screen => emit('edit', screen), themesView, fileInput)

function openScreens(): void {
  if (section.value === 'screens') return
  if (section.value === 'themes' && !confirmLeaveThemes()) return
  section.value = 'screens'
}

function openThemes(): void {
  showThemes()
  section.value = 'themes'
}

function openSettings(): void {
  if (section.value === 'settings') return
  if (section.value === 'themes' && !confirmLeaveThemes()) return
  section.value = 'settings'
}
</script>

<template>
  <div class="dashboard layout-new">
    <NotificationComposer v-if="notificationTargets !== null" :initial-targets="notificationTargets" @close="notificationTargets = null" />
    <IntegrationReminderDialog v-if="reminderOpen" @close="closeIntegrationReminder" />
    <DeviceInfoDialog v-if="infoDeviceId" :device-id="infoDeviceId" @close="infoDeviceId = null" />
    <EnrollTabletPanel v-if="enrolling" @close="enrolling = false" />
    <Esp32PanelsDialog v-if="esp32PanelsOpen" @close="esp32PanelsOpen = false" />

    <header class="dashboard-header">
      <div class="brand"><img class="brand-icon" :src="brandIcon" alt="" width="30" height="30" /><span>Remote Screens</span></div>
      <nav aria-label="Main navigation">
        <button class="nav-tab" :class="{ selected: section === 'screens' }" :aria-current="section === 'screens' ? 'page' : undefined" @click="openScreens">Screens</button>
        <button class="nav-tab" :class="{ selected: section === 'themes' }" :aria-current="section === 'themes' ? 'page' : undefined" @click="openThemes">Themes</button>
        <button class="nav-tab" :class="{ selected: section === 'settings' }" :aria-current="section === 'settings' ? 'page' : undefined" @click="openSettings">Settings</button>
      </nav>
      <div class="header-end">
        <div class="connection" role="status">
          <span class="dot" :class="{ on: state.info?.connected }" />
          <span>{{ state.info?.connected ? 'Connected to' : 'Not connected to' }} {{ state.info?.locationName || 'Home Assistant' }}</span>
        </div>
        <DashboardLayoutSwitch :before-change="confirmLeaveThemes" />
      </div>
    </header>

    <main class="dashboard-content">
      <div v-show="section === 'screens'">
        <section aria-labelledby="screens-title">
          <div class="section-heading screens-heading">
            <div>
              <h1 id="screens-title">Screens</h1>
              <p>A screen is a design. Open one to edit it. More than one tablet can show the same screen.</p>
            </div>
            <div class="pill-actions" role="group" aria-label="Screen actions">
              <button class="ghost" title="Add a screen from a file" @click="chooseFile">Import</button>
              <button class="primary" :aria-expanded="creating" @click="creating = !creating">Create screen</button>
            </div>
            <input ref="fileInput" class="file" type="file" accept=".json,application/json" @change="importChosen" />
          </div>

          <div v-if="creating" class="card create">
            <label class="field grow">Name<input v-model="newName" placeholder="Kitchen" @keyup.enter="create" /></label>
            <label class="field grow">Sized for
              <select v-model="newSize">
                <option v-for="(choice, index) in sizeChoices" :key="choice.label" :value="String(index)">{{ choice.label }}</option>
              </select>
            </label>
            <template v-if="custom">
              <label class="field">Width<input v-model.number="customW" type="number" min="1" step="10" /></label>
              <label class="field">Height<input v-model.number="customH" type="number" min="1" step="10" /></label>
              <label class="field">In
                <select v-model.number="customDpi">
                  <option :value="0">dp</option>
                  <option v-for="density in DENSITIES" :key="density" :value="density">px at {{ density }} dpi</option>
                </select>
              </label>
            </template>
            <div class="row">
              <button @click="creating = false">Cancel</button>
              <button class="primary" @click="create">Create</button>
            </div>
          </div>

          <p v-if="!screens.length && !creating" class="card empty">No screens yet. Make one, then pair a tablet with it.</p>
          <div class="screens">
            <article v-for="screen in screens" :key="screen.id" class="screen">
              <ScreenPreview :screen="screen" />
              <div class="screen-copy">
                <strong>{{ screen.name }}</strong>
                <span>{{ screen.pages.length }} {{ screen.pages.length === 1 ? 'page' : 'pages' }}</span>
                <span v-if="playersOf(screen.id).length" class="tablet-chips">
                  <span v-for="player in playersOf(screen.id)" :key="player.deviceId" class="tablet-chip" :title="status(player)"><MdiIcon name="tablet" :size="14" /><span>{{ player.name }}</span></span>
                </span>
                <span v-else class="unassigned">No tablet assigned</span>
              </div>
              <button class="screen-open" :aria-label="'Edit ' + screen.name" @click="emit('edit', screen)" />
              <div class="menu">
                <button class="icon quiet" :aria-label="'Actions for ' + screen.name" :aria-expanded="screenMenu === screen.id" @click.stop="screenMenu = screenMenu === screen.id ? null : screen.id"><MdiIcon name="dots-vertical" :size="20" /></button>
                <div v-if="screenMenu === screen.id" class="card popup" @click.stop>
                  <button @click="screenMenu = null; duplicate(screen)"><MdiIcon name="content-copy" :size="18" /> Duplicate</button>
                  <button @click="screenMenu = null; exportScreen(screen)"><MdiIcon name="download" :size="18" /> Export</button>
                  <button class="danger" @click="screenMenu = null; remove(screen)"><MdiIcon name="delete-outline" :size="18" /> Delete</button>
                </div>
              </div>
            </article>
          </div>
        </section>

        <section class="tablet-section" aria-labelledby="tablets-title">
          <div class="section-heading">
            <div>
              <h1 id="tablets-title">Tablets</h1>
              <p>Each row is one tablet and the screen it shows.</p>
            </div>
            <div class="pill-actions" role="group" aria-label="Tablet actions">
              <button class="ghost" :class="{ active: intercomOpen }" :aria-pressed="intercomOpen" @click="intercomOpen = !intercomOpen">Intercom</button>
              <button class="ghost" :class="{ active: adbOpen }" :aria-pressed="adbOpen" @click="adbOpen = !adbOpen">ADB</button>
              <button class="ghost" :disabled="!adoptedTablets.length" @click="notificationTargets = []">Send notification</button>
              <a v-if="state.info?.playerApp" class="ghost" href="api/player.apk">Download app ({{ state.info.playerApp }})</a>
              <a v-else class="ghost" :href="playerReleaseUrl(state.info?.version)" target="_blank" rel="noopener">Download app</a>
              <button class="ghost" aria-haspopup="dialog" :aria-expanded="enrolling" @click="enrolling = true">Enroll a tablet</button>
              <button v-if="state.info?.esp32Panels" class="ghost" aria-haspopup="dialog" :aria-expanded="esp32PanelsOpen" @click="esp32PanelsOpen = true">ESP32 panels</button>
            </div>
          </div>

          <IntercomDesk v-if="intercomOpen" class="intercom-panel" />
          <AdbPanel v-if="adbOpen" />
          <BootAnimationPanel v-if="adbOpen" />

          <div class="device-list" role="table" aria-label="Paired tablets">
            <div v-if="waiting.length || adopted.length" class="device-row labels" role="row">
              <span role="columnheader">Tablet</span><span role="columnheader">State</span><span role="columnheader">Battery</span><span role="columnheader">Shows</span><span role="columnheader" class="sr-only">Actions</span>
            </div>
            <div v-for="player in waiting" :key="player.deviceId" class="device-row waiting" role="row">
              <div class="device-name" role="cell">
                <MdiIcon name="tablet" :size="22" />
                <div>
                  <strong>{{ player.name }}</strong>
                  <small>{{ player.widthDp }} × {{ player.heightDp }} dp · pairing code {{ player.pairingCode ?? '—' }}</small>
                </div>
              </div>
              <span class="device-status standby" role="cell"><span class="dot" /> Waiting</span>
              <span class="battery" role="cell">—</span>
              <div role="cell" class="assignment-cell">
                <select :value="assign[player.deviceId] || screens[0]?.id || ''" :disabled="!screens.length" :aria-label="'Screen to show on ' + player.name" @change="assign[player.deviceId] = ($event.target as HTMLSelectElement).value">
                  <option v-if="!screens.length" value="">Create a screen first</option>
                  <option v-for="screen in screens" :key="screen.id" :value="screen.id">{{ screen.name }}</option>
                </select>
              </div>
              <div class="device-actions" role="cell">
                <button class="primary" :disabled="!screens.length" @click="adopt(player)">Pair</button>
              </div>
            </div>
            <div v-for="player in adopted" :key="player.deviceId" class="device-row" :class="{ offline: !player.online }" role="row">
              <div class="device-name" role="cell">
                <MdiIcon :name="player.panel ? 'monitor-small' : 'tablet'" :size="22" />
                <div>
                  <button class="device-info-link" :data-device-info="player.deviceId" :aria-label="player.name + ' device info'" aria-haspopup="dialog" @click="infoDeviceId = player.deviceId">{{ player.name }}</button>
                  <small>{{ player.widthDp }} × {{ player.heightDp }} dp
                    <span v-if="player.kiosk === 'locked' || player.kiosk === 'pinned'" class="kiosk-status" :title="player.online ? (player.kiosk === 'locked' ? 'Kiosk locked' : 'Kiosk pinned') : 'Last reported: kiosk ' + player.kiosk">
                      <MdiIcon :name="player.kiosk === 'locked' ? 'lock' : 'pin'" :size="15" />
                      <span class="sr-only">{{ player.online ? '' : 'Last reported: ' }}{{ player.kiosk === 'locked' ? 'Kiosk locked' : 'Kiosk pinned' }}</span>
                    </span>
                  </small>
                </div>
              </div>
              <span class="device-status" role="cell" :class="player.online ? (player.awake ? 'online' : 'standby') : 'offline'" :title="status(player)">
                <span class="dot" /> {{ player.online ? (player.awake ? 'Online' : 'Standby') : 'Offline' }}
              </span>
              <span v-if="player.panel" class="battery" role="cell" />
              <span v-else class="battery" role="cell" :aria-label="player.battery != null ? player.battery + ' percent battery' : 'Battery unknown'" :class="{ charging: player.charging }">
                <MdiIcon :name="player.battery == null ? 'battery-unknown' : player.charging ? 'battery-charging' : 'battery-outline'" :size="22" /> {{ player.battery != null ? player.battery + '%' : '—' }}
              </span>
              <div role="cell" class="assignment-cell">
                <select class="screen-assignment" :value="player.screenId" :aria-label="'Screen shown on ' + player.name" @change="move(player, ($event.target as HTMLSelectElement).value)">
                  <option v-for="screen in screens" :key="screen.id" :value="screen.id">{{ screen.name }}</option>
                  <option v-if="!screens.some(screen => screen.id === player.screenId)" :value="player.screenId">{{ screenName(player.screenId) }}</option>
                </select>
              </div>
              <div class="device-actions" role="cell">
                <button v-if="player.panel && state.info?.esp32Panels" class="ghost identify" aria-haspopup="dialog" :aria-label="`Rotate ${player.name}`" @click="esp32PanelsOpen = true">Rotate</button>
                <button v-else-if="!player.panel" class="ghost identify" :disabled="!player.online" title="Flash this tablet's name on its display" @click="identify(player)">Identify</button>
                <div class="menu">
                  <button class="icon quiet" :aria-label="'Actions for ' + player.name" :aria-expanded="menu === player.deviceId" @click.stop="menu = menu === player.deviceId ? null : player.deviceId"><MdiIcon name="dots-vertical" :size="22" /></button>
                  <div v-if="menu === player.deviceId" class="card popup" @click.stop>
                    <button @click="menu = null; infoDeviceId = player.deviceId"><MdiIcon name="information-outline" :size="18" /> Device info</button>
                    <button v-if="!player.panel" @click="notifyTablet(player)"><MdiIcon name="bell-outline" :size="18" /> Send notification</button>
                    <button @click="rename(player)"><MdiIcon name="pencil-outline" :size="18" /> Rename</button>
                    <button class="danger" @click="forget(player)"><MdiIcon name="link-off" :size="18" /> Unpair</button>
                  </div>
                </div>
              </div>
            </div>
            <p v-if="!adopted.length && !waiting.length" class="empty">No paired tablets yet. Install the player app on a tablet to get started.</p>
          </div>
        </section>
      </div>

      <ThemesView v-if="themesOpened" v-show="section === 'themes'" ref="themesView" />

      <section v-show="section === 'settings'" aria-labelledby="settings-title">
        <div class="section-heading">
          <div>
            <h1 id="settings-title">Settings</h1>
            <p>Home Assistant integration and crash reporting for every paired tablet.</p>
          </div>
        </div>
        <IntegrationInstallPanel expanded />
        <CrashReportingPanel expanded />
      </section>
    </main>

    <footer class="dashboard-footer">
      <p>
        © {{ copyrightYear }}
        <a :href="SHAFFER_SOFTWORKS_URL" target="_blank" rel="noopener noreferrer">Shaffer Softworks</a>
        ·
        <a :href="GITHUB_URL" target="_blank" rel="noopener noreferrer">GitHub</a>
      </p>
    </footer>
  </div>
</template>
