<script setup lang="ts">
import { ref, watch } from 'vue'
import { chooseDashboardLayout } from '../model/dashboardLayout'
import { playerReleaseUrl } from '../model/playerRelease'
import type { Screen } from '../model/types'
import { playersOf, state } from '../store'
import AdbPanel from './AdbPanel.vue'
import BootAnimationPanel from './BootAnimationPanel.vue'
import DeviceInfoDialog from './DeviceInfoDialog.vue'
import EnrollTabletPanel from './EnrollTabletPanel.vue'
import Esp32PanelsDialog from './Esp32PanelsDialog.vue'
import IntegrationReminderDialog from './IntegrationReminderDialog.vue'
import IntercomDesk from './IntercomDesk.vue'
import MdiIcon from './MdiIcon.vue'
import NotificationComposer from './NotificationComposer.vue'
import NotificationsView from './NotificationsView.vue'
import ScreenPreview from './ScreenPreview.vue'
import SettingsDialog from './SettingsDialog.vue'
import ThemesView from './ThemesView.vue'
import { useNotificationLog } from './useNotificationLog'
import { useScreenDashboard } from './useScreenDashboard'
import brandIcon from '../../../addon/icon.png'
import './dashboard.css'

const emit = defineEmits<{ edit: [screen: Screen] }>()
const themesView = ref<{ isDirty: boolean } | null>(null)
const fileInput = ref<HTMLInputElement | null>(null)

const SHAFFER_SOFTWORKS_URL = 'https://shaffersoftworks.tech/'
const copyrightYear = new Date().getFullYear()

const {
  mainTab,
  themesOpened,
  confirmLeaveThemes,
  showScreens,
  showThemes,
  showNotifications,
  screens,
  waiting,
  adopted,
  adoptedTablets,
  settingsOpen,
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
  tileCount,
  screenName,
  status,
  DENSITIES,
} = useScreenDashboard(screen => emit('edit', screen), themesView, fileInput)

const { entries: notificationEntries, unseen: unseenNotifications, markAllSeen, refreshLog } = useNotificationLog()
// While the tab is open, whatever arrives counts as seen.
watch([mainTab, notificationEntries], () => {
  if (mainTab.value === 'notifications') markAllSeen()
})

function tryStage(): void {
  if (confirmLeaveThemes()) chooseDashboardLayout('stage')
}

function closeComposer(): void {
  notificationTargets.value = null
  void refreshLog()
}
</script>

<template>
  <div class="dashboard">
    <NotificationComposer v-if="notificationTargets !== null" :initial-targets="notificationTargets" @close="closeComposer" />
    <SettingsDialog v-if="settingsOpen" @close="settingsOpen = false" />
    <IntegrationReminderDialog v-if="reminderOpen" @close="closeIntegrationReminder" />
    <DeviceInfoDialog v-if="infoDeviceId" :device-id="infoDeviceId" @close="infoDeviceId = null" />
    <EnrollTabletPanel v-if="enrolling" @close="enrolling = false" />
    <Esp32PanelsDialog v-if="esp32PanelsOpen" @close="esp32PanelsOpen = false" />

    <header class="dashboard-header">
      <div class="brand"><img class="brand-icon" :src="brandIcon" alt="" width="30" height="30" /><span>Remote Screens</span></div>
      <nav aria-label="Main navigation">
        <button
          class="nav-tab"
          :class="{ selected: mainTab === 'screens' }"
          :aria-current="mainTab === 'screens' ? 'page' : undefined"
          @click="showScreens"
        >
          <MdiIcon name="view-grid" :size="22" /> Screens
        </button>
        <button
          class="nav-tab"
          :class="{ selected: mainTab === 'themes' }"
          :aria-current="mainTab === 'themes' ? 'page' : undefined"
          @click="showThemes"
        >
          <MdiIcon name="palette-outline" :size="22" /> Themes
        </button>
        <button
          class="nav-tab"
          :class="{ selected: mainTab === 'notifications' }"
          :aria-current="mainTab === 'notifications' ? 'page' : undefined"
          @click="showNotifications"
        >
          <MdiIcon name="bell-outline" :size="22" /> Notifications
          <span v-if="unseenNotifications && mainTab !== 'notifications'" class="nav-badge" :aria-label="unseenNotifications + ' new'">{{ unseenNotifications }}</span>
        </button>
      </nav>
      <div class="connection" role="status">
        <MdiIcon name="home-assistant" :size="23" />
        <span class="dot" :class="{ on: state.info?.connected }" />
        <span>{{ state.info?.connected ? 'Connected to' : 'Not connected to' }} {{ state.info?.locationName || 'Home Assistant' }}</span>
      </div>
      <span v-if="state.info?.demo" class="demo-badge">Demo</span>
      <button class="try-stage" title="Your screens, the editor and your tablets on one page" @click="tryStage">Try the Stage design</button>
      <button class="settings-button" aria-label="Settings" title="Settings" @click="settingsOpen = true"><MdiIcon name="cog-outline" :size="24" /></button>
    </header>

    <main class="dashboard-content">
      <div v-show="mainTab === 'screens'">
        <section aria-labelledby="screens-title">
          <div class="section-heading screens-heading">
            <div>
              <h1 id="screens-title">Your screens</h1>
              <p>Design and manage your Remote Screens dashboards for your wall tablets.</p>
            </div>
            <div class="screen-actions" role="group" aria-label="Screen actions">
              <button class="secondary-action" title="Add a screen from a file" @click="chooseFile"><MdiIcon name="download" :size="18" /> Import</button>
              <button class="primary" :aria-expanded="creating" @click="creating = !creating"><MdiIcon name="plus" :size="20" /> Create screen</button>
            </div>
            <input ref="fileInput" class="file" type="file" accept=".json,application/json" @change="importChosen" />
          </div>

          <div v-if="creating" class="card create">
            <label class="field grow"
              >Name<input v-model="newName" placeholder="Kitchen" @keyup.enter="create"
            /></label>
            <label class="field grow">
              Sized for
              <select v-model="newSize">
                <option v-for="(c, i) in sizeChoices" :key="c.label" :value="String(i)">
                  {{ c.label }}
                </option>
              </select>
            </label>
            <template v-if="custom">
              <label class="field"
                >Width<input v-model.number="customW" type="number" min="1" step="10"
              /></label>
              <label class="field"
                >Height<input v-model.number="customH" type="number" min="1" step="10"
              /></label>
              <label class="field">
                In
                <select v-model.number="customDpi">
                  <option :value="0">dp</option>
                  <option v-for="d in DENSITIES" :key="d" :value="d">px at {{ d }} dpi</option>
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
            <article v-for="s in screens" :key="s.id" class="screen">
              <button class="screen-open" :aria-label="'Edit ' + s.name" @click="emit('edit', s)" />
              <ScreenPreview :screen="s" />
              <div class="screen-footer">
                <div class="screen-description">
                  <h2>{{ s.name }}</h2>
                  <p><MdiIcon name="layers-outline" :size="17" /> {{ s.pages.length }} {{ s.pages.length === 1 ? 'page' : 'pages' }} · {{ tileCount(s) }} {{ tileCount(s) === 1 ? 'tile' : 'tiles' }}</p>
                </div>
                <div class="screen-tablets">
                  <span v-for="p in playersOf(s.id)" :key="p.deviceId" class="chip" :title="status(p)"><MdiIcon name="tablet" :size="17" /> {{ p.name }}</span>
                  <span v-if="!playersOf(s.id).length" class="unassigned">No tablet assigned</span>
                </div>
                <div class="menu">
                  <button class="icon quiet" :aria-label="'Actions for ' + s.name" :aria-expanded="screenMenu === s.id" @click.stop="screenMenu = screenMenu === s.id ? null : s.id"><MdiIcon name="dots-vertical" :size="22" /></button>
                  <div v-if="screenMenu === s.id" class="card popup" @click.stop>
                    <button @click="screenMenu = null; duplicate(s)"><MdiIcon name="content-copy" :size="18" /> Duplicate</button>
                    <button @click="screenMenu = null; exportScreen(s)"><MdiIcon name="download" :size="18" /> Export</button>
                    <button class="danger" @click="screenMenu = null; remove(s)"><MdiIcon name="delete-outline" :size="18" /> Delete</button>
                  </div>
                </div>
              </div>
            </article>
          </div>
        </section>

        <section class="tablet-section" aria-labelledby="tablets-title">
          <div class="section-heading">
            <div>
              <h2 id="tablets-title">Tablets</h2>
              <p>Manage your Android tablets, assign screens and run device tools.</p>
            </div>
            <div class="segmented" role="group" aria-label="Tablet actions">
              <button :class="{ active: intercomOpen }" :aria-expanded="intercomOpen" aria-controls="intercom-desk" @click="intercomOpen = !intercomOpen"><MdiIcon name="microphone-outline" :size="20" /> Intercom</button>
              <button :class="{ active: adbOpen }" :aria-expanded="adbOpen" aria-controls="adb-panel" @click="adbOpen = !adbOpen"><MdiIcon name="console" :size="20" /> ADB</button>
              <button :disabled="!adoptedTablets.length" @click="notificationTargets = []"><MdiIcon name="bell-outline" :size="20" /> Send notification</button>
            </div>
          </div>

          <div v-if="waiting.length" class="pairing" aria-label="Tablets waiting to pair">
            <div v-for="p in waiting" :key="p.deviceId" class="pairing-row">
              <MdiIcon class="pairing-icon" name="tablet" :size="42" />
              <div class="pairing-copy">
                <h3>{{ waiting.length === 1 ? 'Tablet waiting to pair' : p.name + ' waiting to pair' }}</h3>
                <p>Check this code matches your tablet.</p>
                <small>{{ p.name }} · {{ p.widthDp }} × {{ p.heightDp }} dp</small>
              </div>
              <div class="pairing-code"><span>Pairing code</span><strong>{{ p.pairingCode ?? '—' }}</strong></div>
              <label class="pairing-select">Assign screen
                <select :value="assign[p.deviceId] || screens[0]?.id || ''" :disabled="!screens.length" @change="assign[p.deviceId] = ($event.target as HTMLSelectElement).value">
                  <option v-if="!screens.length" value="">Create a screen first</option>
                  <option v-for="s in screens" :key="s.id" :value="s.id">{{ s.name }}</option>
                </select>
              </label>
              <button class="primary pair-button" :disabled="!screens.length" @click="adopt(p)">Pair</button>
            </div>
          </div>

          <IntercomDesk v-if="intercomOpen" id="intercom-desk" class="intercom-panel" />
          <AdbPanel v-if="adbOpen" id="adb-panel" />
          <BootAnimationPanel v-if="adbOpen" />

          <div class="tablet-setup">
            <p><MdiIcon name="plus-circle-outline" :size="18" /> Add a tablet: install the player app, or enroll a factory-reset tablet as a kiosk.</p>
            <div class="setup-actions">
              <a v-if="state.info?.playerApp" href="api/player.apk"><MdiIcon name="download" :size="18" /> Download app ({{ state.info.playerApp }})</a>
              <a v-else :href="playerReleaseUrl(state.info?.version)" target="_blank" rel="noopener"><MdiIcon name="download" :size="18" /> Download app <span class="sr-only">from GitHub releases</span></a>
              <button aria-haspopup="dialog" :aria-expanded="enrolling" @click="enrolling = true"><MdiIcon name="qrcode-scan" :size="18" /> Enroll a tablet</button>
              <button v-if="state.info?.esp32Panels" aria-haspopup="dialog" :aria-expanded="esp32PanelsOpen" @click="esp32PanelsOpen = true"><MdiIcon name="monitor-small" :size="18" /> ESP32 panels</button>
            </div>
          </div>

          <div class="device-list" role="table" aria-label="Paired tablets">
            <div v-if="adopted.length" class="device-row labels" role="row">
              <span role="columnheader">Device</span><span role="columnheader">State</span><span role="columnheader">Battery</span><span role="columnheader">Assigned screen</span><span role="columnheader" class="sr-only">Actions</span>
            </div>
            <div v-for="p in adopted" :key="p.deviceId" class="device-row" role="row">
              <div class="device-name" role="cell">
                <MdiIcon :name="p.panel ? 'monitor-small' : 'tablet'" :size="27" />
                <div><button class="device-info-link" :data-device-info="p.deviceId" :aria-label="p.name + ' device info'" aria-haspopup="dialog" @click="infoDeviceId = p.deviceId">{{ p.name }}</button><small>{{ p.widthDp }} × {{ p.heightDp }} dp
                  <span v-if="p.kiosk === 'locked' || p.kiosk === 'pinned'" class="kiosk-status" :title="p.online ? (p.kiosk === 'locked' ? 'Kiosk locked' : 'Kiosk pinned') : 'Last reported: kiosk ' + p.kiosk">
                    <MdiIcon :name="p.kiosk === 'locked' ? 'lock' : 'pin'" :size="15" />
                    <span class="sr-only">{{ p.online ? '' : 'Last reported: ' }}{{ p.kiosk === 'locked' ? 'Kiosk locked' : 'Kiosk pinned' }}</span>
                  </span>
                </small></div>
              </div>
              <span class="device-status" role="cell" :class="p.online ? (p.awake ? 'online' : 'standby') : 'offline'" :title="status(p)">
                <span class="dot" /> {{ p.online ? (p.awake ? 'Online' : 'Standby') : 'Offline' }}
              </span>
              <span v-if="p.panel" class="battery" role="cell" />
              <span v-else class="battery" role="cell" :aria-label="p.battery != null ? p.battery + ' percent battery' : 'Battery unknown'" :class="{ charging: p.charging }"><MdiIcon :name="p.battery == null ? 'battery-unknown' : p.charging ? 'battery-charging' : 'battery-outline'" :size="22" /> {{ p.battery != null ? p.battery + '%' : '—' }}</span>
              <div role="cell" class="assignment-cell"><select class="screen-assignment" :value="p.screenId" :aria-label="'Screen shown on ' + p.name" @change="move(p, ($event.target as HTMLSelectElement).value)">
                <option v-for="s in screens" :key="s.id" :value="s.id">{{ s.name }}</option>
                <option v-if="!screens.some(s => s.id === p.screenId)" :value="p.screenId">{{ screenName(p.screenId) }}</option>
              </select></div>
              <div class="device-actions" role="cell">
                <button v-if="p.panel && state.info?.esp32Panels" class="identify" aria-haspopup="dialog" :aria-label="`Rotate ${p.name}`" @click="esp32PanelsOpen = true">Rotate</button>
                <button v-else-if="!p.panel" class="identify" :disabled="!p.online" title="Flash this tablet's name on its display" @click="identify(p)"><MdiIcon name="crosshairs-gps" :size="18" /> Identify</button>
                <div class="menu">
                  <button class="icon quiet" :aria-label="'Actions for ' + p.name" :aria-expanded="menu === p.deviceId" @click.stop="menu = menu === p.deviceId ? null : p.deviceId"><MdiIcon name="dots-vertical" :size="22" /></button>
                  <div v-if="menu === p.deviceId" class="card popup" @click.stop>
                    <button @click="menu = null; infoDeviceId = p.deviceId"><MdiIcon name="information-outline" :size="18" /> Device info</button>
                    <button v-if="!p.panel" @click="notifyTablet(p)"><MdiIcon name="bell-outline" :size="18" /> Send notification</button>
                    <button @click="rename(p)"><MdiIcon name="pencil-outline" :size="18" /> Rename</button>
                    <button class="danger" @click="forget(p)"><MdiIcon name="link-off" :size="18" /> Unpair</button>
                  </div>
                </div>
              </div>
            </div>
            <p v-if="!adopted.length" class="empty">No paired tablets yet. Install the player app on a tablet to get started.</p>
          </div>
        </section>
      </div>

      <NotificationsView v-if="mainTab === 'notifications'" @compose="notificationTargets = []" />

      <ThemesView v-if="themesOpened" v-show="mainTab === 'themes'" ref="themesView" />
    </main>

    <footer class="dashboard-footer">
      <p>
        © {{ copyrightYear }}
        <a :href="SHAFFER_SOFTWORKS_URL" target="_blank" rel="noopener noreferrer">Shaffer Softworks</a>
      </p>
    </footer>
  </div>
</template>
