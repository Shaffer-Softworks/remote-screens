<script setup lang="ts">
// The Stage design: the open screen in the middle with its settings on the right, and every screen along the bottom.
// It is the home page and the editor in one. The tablets, which show those screens, have a page of their own,
// and so do the tools.
import { ref, watch } from 'vue'
import { chooseDashboardLayout } from '../../model/dashboardLayout'
import type { StageTab } from '../../model/stage'
import type { Screen } from '../../model/types'
import { dirty, editing, open, state } from '../../store'
import DeviceInfoDialog from '../DeviceInfoDialog.vue'
import EnrollTabletPanel from '../EnrollTabletPanel.vue'
import Esp32PanelsDialog from '../Esp32PanelsDialog.vue'
import IntegrationReminderDialog from '../IntegrationReminderDialog.vue'
import MdiIcon from '../MdiIcon.vue'
import NotificationComposer from '../NotificationComposer.vue'
import NotificationsView from '../NotificationsView.vue'
import SettingsDialog from '../SettingsDialog.vue'
import ThemesView from '../ThemesView.vue'
import { useNotificationLog } from '../useNotificationLog'
import { useScreenDashboard } from '../useScreenDashboard'
import brandIcon from '../../../../addon/icon.png'
import '../dashboard.css'
import StageStrip from './StageStrip.vue'
import StageTablets from './StageTablets.vue'
import StageTools from './StageTools.vue'
import StageWorkspace from './StageWorkspace.vue'
import type { NewPageKind } from '../../model/starterPages'

const TABS: { id: StageTab; label: string }[] = [
  { id: 'add', label: 'Add' },
  { id: 'selected', label: 'Selected' },
  { id: 'page', label: 'Page' },
  { id: 'screen', label: 'Screen' },
]
const PANEL_ID = 'stage-screen-settings'

const themesView = ref<{ isDirty: boolean } | null>(null)
const fileInput = ref<HTMLInputElement | null>(null)
const dashboard = useScreenDashboard(openScreen, themesView, fileInput)
const {
  mainTab,
  themesOpened,
  confirmLeaveThemes,
  showScreens,
  showTablets,
  showTools,
  showThemes,
  showNotifications,
  screens,
  waiting,
  settingsOpen,
  infoDeviceId,
  creating,
  enrolling,
  esp32PanelsOpen,
  notificationTargets,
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
  move,
  status,
  DENSITIES,
} = dashboard

const { entries, unseen, markAllSeen, refreshLog } = useNotificationLog()
// While the tab is open, whatever arrives counts as seen.
watch([mainTab, entries], () => {
  if (mainTab.value === 'notifications') markAllSeen()
})

function closeComposer(): void {
  notificationTargets.value = null
  void refreshLog()
}

const workspace = ref<InstanceType<typeof StageWorkspace> | null>(null)
const tab = ref<StageTab>('add')
const bigger = ref(false)

function openScreen(screen: Screen): void {
  if (screen.id !== editing.value?.id) {
    if (dirty.value && !confirm('Leave without saving?')) return
    open(screen)
  }
  showScreens()
}

function openPage(pageId: string): void {
  showScreens()
  workspace.value?.showPage(pageId)
}

function addPage(kind: NewPageKind): void {
  showScreens()
  workspace.value?.addPage(kind)
}

/** The form is beside the open screen, so it is brought into view first. */
function toggleCreate(): void {
  creating.value = mainTab.value === 'screens' ? !creating.value : true
  showScreens()
}

// One screen is always open: the one brought from the other design, or the first. Another takes over when it is deleted.
watch(
  screens,
  list => {
    if (!list.some(screen => screen.id === editing.value?.id)) open(list[0] ?? null)
  },
  { immediate: true },
)

/** The open screen as it was last saved, for the actions that work on the add-on's copy. */
function withSaved(action: (screen: Screen) => unknown): void {
  const saved = screens.value.find(screen => screen.id === editing.value?.id)
  if (saved) void action(saved)
}

/** Back to the current design, with this screen still open there and nothing unsaved lost. */
function showCurrent(): void {
  if (!confirmLeaveThemes()) return
  workspace.value?.carryOver()
  chooseDashboardLayout('current')
}
</script>

<template>
  <div class="stage">
    <div class="dashboard dialogs">
      <NotificationComposer
        v-if="notificationTargets !== null"
        :initial-targets="notificationTargets"
        @close="closeComposer"
      />
      <SettingsDialog v-if="settingsOpen" @close="settingsOpen = false" />
      <IntegrationReminderDialog v-if="reminderOpen" @close="closeIntegrationReminder" />
      <DeviceInfoDialog v-if="infoDeviceId" :device-id="infoDeviceId" @close="infoDeviceId = null" />
      <EnrollTabletPanel v-if="enrolling" @close="enrolling = false" />
      <Esp32PanelsDialog v-if="esp32PanelsOpen" @close="esp32PanelsOpen = false" />
    </div>

    <div class="dashboard top">
      <header class="dashboard-header">
        <div class="brand">
          <img class="brand-icon" :src="brandIcon" alt="" width="26" height="26" />
          <span>Remote Screens</span>
        </div>
        <nav aria-label="Main navigation">
          <button
            class="nav-tab"
            :class="{ selected: mainTab === 'screens' }"
            :aria-current="mainTab === 'screens' ? 'page' : undefined"
            @click="showScreens"
          >
            Screens
          </button>
          <button
            class="nav-tab"
            :class="{ selected: mainTab === 'tablets' }"
            :aria-current="mainTab === 'tablets' ? 'page' : undefined"
            @click="showTablets"
          >
            Tablets
            <span
              v-if="waiting.length"
              class="nav-badge"
              :aria-label="`${waiting.length} waiting to pair`"
              >{{ waiting.length }}</span
            >
          </button>
          <button
            class="nav-tab"
            :class="{ selected: mainTab === 'themes' }"
            :aria-current="mainTab === 'themes' ? 'page' : undefined"
            @click="showThemes"
          >
            Themes
          </button>
          <button
            class="nav-tab"
            :class="{ selected: mainTab === 'notifications' }"
            :aria-current="mainTab === 'notifications' ? 'page' : undefined"
            @click="showNotifications"
          >
            Notifications
            <span
              v-if="unseen && mainTab !== 'notifications'"
              class="nav-badge"
              :aria-label="`${unseen} new`"
              >{{ unseen }}</span
            >
          </button>
          <button
            class="nav-tab"
            :class="{ selected: mainTab === 'tools' }"
            :aria-current="mainTab === 'tools' ? 'page' : undefined"
            @click="showTools"
          >
            Tools
          </button>
        </nav>
        <div class="connection" role="status">
          <span class="dot" :class="{ on: state.info?.connected }" />
          <span
            >{{ state.info?.connected ? 'Connected to' : 'Not connected to' }}
            {{ state.info?.locationName || 'Home Assistant' }}</span
          >
        </div>
        <span v-if="state.info?.demo" class="demo-badge">Demo</span>
        <button
          class="to-current"
          title="Go back to the current design. This screen stays open, with its unsaved edits."
          @click="showCurrent"
        >
          Current design
        </button>
        <button
          class="settings-button"
          aria-label="Settings"
          title="Settings"
          @click="settingsOpen = true"
        >
          <MdiIcon name="cog-outline" :size="22" />
        </button>
      </header>
    </div>

    <div v-show="mainTab === 'screens' || mainTab === 'tablets'" class="body">
      <StageTablets
        v-show="mainTab === 'tablets'"
        :dashboard="dashboard"
        @open-screen="openScreen"
        @show-tools="showTools"
      />
      <div v-show="mainTab === 'screens'" class="main">
        <StageWorkspace
          v-if="editing"
          :key="editing.id"
          ref="workspace"
          v-model:tab="tab"
          v-model:bigger="bigger"
          :active="mainTab === 'screens'"
          :panel="`#${PANEL_ID}`"
          @duplicate="withSaved(duplicate)"
          @export="withSaved(exportScreen)"
          @remove="withSaved(remove)"
          @show-tablets="showTablets"
        />
        <section v-else class="none">
          <h1>No screens yet</h1>
          <p class="muted">Make one, then pair a tablet with it.</p>
          <button class="primary" @click="creating = true">New screen</button>
        </section>

        <aside v-show="!bigger && (editing || creating)" class="panel" aria-label="Settings">
          <form v-if="creating" class="create" @submit.prevent="create">
            <h2>New screen</h2>
            <label class="field">Name<input v-model="newName" placeholder="Kitchen" /></label>
            <label class="field">
              Sized for
              <select v-model="newSize">
                <option v-for="(choice, i) in sizeChoices" :key="choice.label" :value="String(i)">
                  {{ choice.label }}
                </option>
              </select>
            </label>
            <div v-if="custom" class="row">
              <label class="field"
                >Width<input v-model.number="customW" type="number" min="1" step="10"
              /></label>
              <label class="field"
                >Height<input v-model.number="customH" type="number" min="1" step="10"
              /></label>
              <label class="field"
                >In
                <select v-model.number="customDpi">
                  <option :value="0">dp</option>
                  <option v-for="density in DENSITIES" :key="density" :value="density">
                    px at {{ density }} dpi
                  </option>
                </select>
              </label>
            </div>
            <div class="row">
              <button type="submit" class="primary">Create</button>
              <button type="button" @click="creating = false">Cancel</button>
            </div>
          </form>
          <div v-show="editing" class="tabs" role="group" aria-label="Settings for">
            <button
              v-for="entry in TABS"
              :key="entry.id"
              :aria-pressed="tab === entry.id"
              @click="tab = entry.id"
            >
              {{ entry.label }}
            </button>
          </div>
          <div class="panel-body">
            <div :id="PANEL_ID" />
          </div>
        </aside>
      </div>
      <StageStrip
        v-show="!bigger || mainTab === 'tablets'"
        :screens="screens"
        :open="mainTab === 'tablets' ? null : editing"
        :open-page-id="editing ? workspace?.openPageId : undefined"
        :creating="creating"
        :status-of="status"
        @open-screen="openScreen"
        @open-page="openPage"
        @add-page="addPage"
        @assign="move"
        @create="toggleCreate"
        @import="chooseFile"
      />
      <input
        ref="fileInput"
        class="file"
        type="file"
        accept=".json,application/json"
        @change="importChosen"
      />
    </div>

    <!-- Kept while hidden, so an intercom call goes on. -->
    <StageTools v-show="mainTab === 'tools'" :dashboard="dashboard" />

    <div v-show="mainTab === 'themes' || mainTab === 'notifications'" class="dashboard other">
      <main class="dashboard-content">
        <NotificationsView
          v-if="mainTab === 'notifications'"
          @compose="notificationTargets = []"
        />
        <ThemesView v-if="themesOpened" v-show="mainTab === 'themes'" ref="themesView" />
      </main>
    </div>
  </div>
</template>

<style scoped>
.stage {
  display: flex;
  flex-direction: column;
  height: 100vh;
  height: 100dvh;
  overflow: hidden;
  color-scheme: dark;
  background: var(--bg);
  color: var(--ink);
}

/* The editor's own parts, with the dashboard's corners. The device keeps the tablet's look. */
.stage :where(button:not(.icon), input, select, textarea):where(:not(.device *)) {
  border-radius: 7px;
}

.stage :where(button, select, input, textarea):focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: 1px;
}

.stage :deep(.segments button[aria-pressed='true']),
.stage :deep(.segments button.active) {
  border-color: var(--accent);
  background: #203853;
  color: #9acaff;
}

.stage :deep(.segments) {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.dialogs {
  display: contents;
}

.top {
  flex: none;
  min-height: 0;
}

.top .dashboard-header {
  min-height: 52px;
  padding: 0 16px;
  gap: 14px;
}

.top .brand {
  gap: 10px;
  font-size: 18px;
}

.top button.nav-tab {
  padding: 12px 16px;
}

.top .to-current {
  white-space: nowrap;
}

.body,
.main {
  flex: 1;
  min-height: 0;
  display: flex;
}

.body {
  flex-direction: column;
}

.none {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 12px;
}

.none p {
  margin: 0;
}

.panel {
  flex: none;
  width: 340px;
  min-height: 0;
  display: flex;
  flex-direction: column;
  border-left: 1px solid var(--line);
  background: #191a1c;
}

.create {
  flex: none;
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 16px;
  border-bottom: 1px solid var(--line);
  background: var(--card);
}

.tabs {
  flex: none;
  display: flex;
  padding: 0 8px;
  border-bottom: 1px solid var(--line);
}

.tabs button {
  flex: 1 0 auto;
  height: 42px;
  padding: 0 6px;
  border: 0;
  border-radius: 0;
  background: transparent;
  color: var(--muted);
}

.tabs button[aria-pressed='true'] {
  color: var(--accent);
  box-shadow: inset 0 -3px 0 var(--accent);
}

.panel-body {
  flex: 1;
  min-height: 0;
  overflow: hidden auto;
  padding: 16px;
  scrollbar-width: thin;
  scrollbar-color: #4c4e52 transparent;
}

.file {
  display: none;
}

.other {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
}

@media (max-width: 900px) {
  .stage {
    height: auto;
    min-height: 100vh;
    overflow: visible;
  }

  .main {
    flex-direction: column;
  }

  .panel {
    width: auto;
    border-left: 0;
    border-top: 1px solid var(--line);
  }
}
</style>
