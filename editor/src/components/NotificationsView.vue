<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { api } from '../api'
import {
  WHEN_CHOICES,
  buttonPresses,
  deliveryOf,
  formatTime,
  isOpenAnywhere,
  kindLabel,
  logStats,
  serviceCallYaml,
  sourceLabel,
  statusCell,
  tabletColumns,
  timeline,
  type LoggedNotification,
  type NotificationKind,
  type NotificationLogSettings,
} from '../model/notificationLog'
import { withoutPanels } from '../model/panelSupport'
import { attempt, state, toast } from '../store'
import MdiIcon from './MdiIcon.vue'
import { useNotificationLog } from './useNotificationLog'

const emit = defineEmits<{ compose: [] }>()

const { entries: allEntries, settings, revision, refreshLog } = useNotificationLog()

const RETENTION_CHOICES = [1, 3, 7, 14, 30, 90]
const LEVEL_DOT: Record<string, string> = { info: 'var(--accent)', warning: 'var(--warning)', danger: 'var(--danger)' }

const filters = reactive({ search: '', tablet: '', kind: '' as NotificationKind | '', level: '', hours: 24 * 7 })
const entries = ref<LoggedNotification[]>([])
const loaded = ref(false)
const expandedId = ref<string | null>(null)
const settingsOpen = ref(false)
const busyId = ref<string | null>(null)

const paired = computed(() => state.players.filter(player => player.screenId))
/** Only the Android app has the shade. */
const tablets = computed(() => withoutPanels(paired.value))
const columns = computed(() => tabletColumns(paired.value, allEntries.value))
const stats = computed(() => logStats(allEntries.value))
const isFiltered = computed(
  () => !!filters.search.trim() || !!filters.tablet || !!filters.kind || !!filters.level || filters.hours !== 24 * 7,
)
const whenLabel = computed(() => WHEN_CHOICES.find(choice => choice.hours === filters.hours)?.label.toLowerCase() ?? '')

let searchTimer: ReturnType<typeof setTimeout> | undefined
async function load(): Promise<void> {
  const since = filters.hours ? Date.now() - filters.hours * 3_600_000 : undefined
  try {
    const response = await api.notificationLog({
      tablet: filters.tablet,
      kind: filters.kind,
      level: filters.level,
      since,
      search: filters.search,
    })
    entries.value = response.entries
  } catch (cause) {
    toast(cause instanceof Error ? cause.message : 'Could not load the notification log')
  } finally {
    loaded.value = true
  }
}
watch(() => [filters.tablet, filters.kind, filters.level, filters.hours], () => void load())
watch(() => filters.search, () => {
  clearTimeout(searchTimer)
  searchTimer = setTimeout(load, 250)
})
watch(revision, () => void load(), { immediate: true })

function toggle(entry: LoggedNotification): void {
  expandedId.value = expandedId.value === entry.id ? null : entry.id
}

async function clearEverywhere(entry: LoggedNotification): Promise<void> {
  busyId.value = entry.id
  const done = await attempt(() => api.clearLoggedNotification(entry.id).then(() => true))
  busyId.value = null
  if (!done) return
  if (expandedId.value === entry.id) expandedId.value = null
  toast(`Cleared “${entry.title}” from every tablet`)
  await refreshLog()
}

async function sendAgain(entry: LoggedNotification): Promise<void> {
  busyId.value = entry.id
  const result = await attempt(() => api.resendLoggedNotification(entry.id))
  busyId.value = null
  if (!result) return
  const sent = result.devices.filter(device => device.status === 'sent').length
  toast(`Sent again to ${sent} of ${result.devices.length} ${result.devices.length === 1 ? 'tablet' : 'tablets'}`)
  await refreshLog()
}

async function copyServiceCall(entry: LoggedNotification): Promise<void> {
  const yaml = serviceCallYaml(entry)
  if (!yaml) return
  try {
    await navigator.clipboard.writeText(yaml)
    toast('Copied the service call')
  } catch {
    toast('Could not copy: the browser blocked the clipboard')
  }
}

async function saveSettings(change: Partial<NotificationLogSettings>): Promise<void> {
  const saved = await attempt(() => api.saveNotificationSettings({ ...settings.value, ...change }))
  if (saved) settings.value = saved
  await refreshLog()
}

function hasShade(deviceId: string): boolean {
  return settings.value.allTablets || settings.value.shadeTablets.includes(deviceId)
}

function toggleShade(deviceId: string, isChecked: boolean): void {
  const current = settings.value.allTablets ? tablets.value.map(player => player.deviceId) : settings.value.shadeTablets
  const next = isChecked ? [...new Set([...current, deviceId])] : current.filter(id => id !== deviceId)
  const isEveryone = tablets.value.every(player => next.includes(player.deviceId))
  void saveSettings({ allTablets: isEveryone, shadeTablets: isEveryone ? [] : next })
}

async function clearLog(): Promise<void> {
  if (!confirm('Clear the whole notification log? Tablets keep what is on screen now.')) return
  await attempt(api.clearNotificationLog)
  await refreshLog()
}

function itemCount(count: number, word: string): string {
  return `${count} ${count === 1 ? word : word + 's'}`
}
</script>

<template>
  <div class="notifications">
    <div class="section-heading">
      <div>
        <h1 id="notifications-title">Notifications</h1>
        <p>What your automations and this page sent to the tablets, and what each tablet did with it.</p>
      </div>
      <div class="screen-actions" role="group" aria-label="Notification actions">
        <button class="secondary-action" :aria-expanded="settingsOpen" aria-controls="notification-settings" @click="settingsOpen = !settingsOpen">
          <MdiIcon name="cog-outline" :size="18" /> Settings
        </button>
        <button class="primary" :disabled="!paired.length" @click="emit('compose')"><MdiIcon name="bell-plus-outline" :size="20" /> Send notification</button>
      </div>
    </div>

    <div class="stats" role="list" aria-label="Summary">
      <div class="stat" role="listitem">
        <span>Today</span><strong>{{ stats.today }} sent</strong>
      </div>
      <div class="stat" role="listitem">
        <span>Open alerts</span>
        <strong :class="{ bad: stats.openAlerts }">{{ stats.openAlerts ? itemCount(stats.openAlerts, 'alert') + ' waiting' : 'None waiting' }}</strong>
      </div>
      <div class="stat" role="listitem">
        <span>Waiting for offline tablets</span>
        <strong :class="{ waiting: stats.queued }">{{ stats.queued ? `${stats.queued} queued for ${stats.queuedFor.join(', ')}` : 'Nothing queued' }}</strong>
      </div>
    </div>

    <div class="layout">
      <div class="log">
        <div class="filters" role="search">
          <label class="search">
            <MdiIcon name="magnify" :size="20" />
            <span class="sr-only">Search</span>
            <input v-model="filters.search" type="search" placeholder="Search title or message" />
          </label>
          <select v-model="filters.tablet" aria-label="Tablet">
            <option value="">All tablets</option>
            <option v-for="column in columns" :key="column.deviceId" :value="column.deviceId">{{ column.name }}</option>
          </select>
          <select v-model="filters.kind" aria-label="Kind">
            <option value="">Banners, alerts and spoken</option>
            <option value="banner">Banners</option>
            <option value="alert">Alerts</option>
            <option value="announcement">Spoken</option>
          </select>
          <select v-model="filters.level" aria-label="Level">
            <option value="">Any level</option>
            <option value="info">Info</option>
            <option value="warning">Warning</option>
            <option value="danger">Danger</option>
          </select>
          <select v-model.number="filters.hours" aria-label="When">
            <option v-for="choice in WHEN_CHOICES" :key="choice.hours" :value="choice.hours">{{ choice.label }}</option>
          </select>
        </div>

        <section v-if="loaded && !entries.length" class="card empty-log" aria-live="polite">
          <div class="empty-icon"><MdiIcon name="bell-outline" :size="30" /></div>
          <h2 v-if="isFiltered">Nothing matches these filters</h2>
          <h2 v-else>No notifications in the last {{ settings.retentionDays }} {{ settings.retentionDays === 1 ? 'day' : 'days' }}</h2>
          <p v-if="isFiltered">Nothing {{ whenLabel }} matches. Clear the search or pick another tablet, kind or level.</p>
          <p v-else>
            Notifications show up here when an automation calls <code>remote_screens.send_notification</code> or
            <code>show_alert</code>, when Home Assistant speaks on a tablet, or when you send one from this page.
          </p>
          <button v-if="!isFiltered" class="primary" :disabled="!paired.length" @click="emit('compose')">Send a test notification</button>
        </section>

        <div v-else-if="entries.length" class="card table-wrap">
          <table>
            <thead>
              <tr>
                <th scope="col">Time</th>
                <th scope="col">Notification</th>
                <th scope="col">Kind</th>
                <th scope="col">From</th>
                <th v-for="column in columns" :key="column.deviceId" scope="col">{{ column.name }}</th>
                <th scope="col"><span class="sr-only">Actions</span></th>
              </tr>
            </thead>
            <tbody>
              <template v-for="entry in entries" :key="entry.id">
                <tr class="entry" :class="{ open: isOpenAnywhere(entry), expanded: expandedId === entry.id }">
                  <td class="time">{{ formatTime(entry.at) }}</td>
                  <td>
                    <button class="row-toggle" :aria-expanded="expandedId === entry.id" :aria-controls="'detail-' + entry.id" @click="toggle(entry)">
                      <span class="level-dot" :style="{ background: LEVEL_DOT[entry.level ?? 'info'] ?? LEVEL_DOT.info }" />
                      <strong>{{ entry.kind === 'announcement' ? `“${entry.title}”` : entry.title }}</strong>
                      <MdiIcon :name="expandedId === entry.id ? 'chevron-up' : 'chevron-down'" :size="18" />
                    </button>
                    <div v-if="entry.message && expandedId !== entry.id" class="muted line">{{ entry.message }}</div>
                  </td>
                  <td>{{ kindLabel(entry) }}</td>
                  <td class="muted">{{ sourceLabel(entry) }}</td>
                  <td v-for="column in columns" :key="column.deviceId" :class="'tone-' + statusCell(entry, column.deviceId).tone">
                    {{ statusCell(entry, column.deviceId).label }}
                  </td>
                  <td>
                    <button v-if="isOpenAnywhere(entry)" class="small" :disabled="busyId === entry.id" @click="clearEverywhere(entry)">Clear everywhere</button>
                  </td>
                </tr>
                <tr v-if="expandedId === entry.id" :id="'detail-' + entry.id" class="detail" :class="{ open: isOpenAnywhere(entry) }">
                  <td :colspan="columns.length + 5">
                    <div class="detail-panels">
                      <div class="panel">
                        <div class="muted">What was sent</div>
                        <div class="message">{{ entry.message || entry.title }}</div>
                        <div class="chips">
                          <span class="chip" :class="'level-' + (entry.level ?? 'info')">{{ (entry.level ?? 'info').replace(/^./, letter => letter.toUpperCase()) }}</span>
                          <span v-if="entry.wake" class="chip">Wakes the screen</span>
                          <span v-if="entry.camera" class="chip">Camera: {{ entry.camera }}</span>
                          <span v-if="entry.tag" class="chip">Tag: {{ entry.tag }}</span>
                        </div>
                        <template v-if="entry.buttons?.length || buttonPresses(entry).length">
                          <div class="muted">Buttons</div>
                          <ul class="plain">
                            <li v-for="button in entry.buttons" :key="button.title">
                              <strong>{{ button.title }}</strong>
                              <span v-if="button.service || button.action" class="muted">{{ ' · ' + (button.service ? 'calls ' + button.service : 'sends ' + button.action) }}</span>
                            </li>
                            <li v-for="press in buttonPresses(entry)" :key="press" class="muted">{{ press }}</li>
                          </ul>
                        </template>
                        <div class="row">
                          <button :disabled="busyId === entry.id" @click="clearEverywhere(entry)">Clear everywhere</button>
                          <button :disabled="busyId === entry.id || (!entry.request && !entry.mediaUrl)" @click="sendAgain(entry)">Send again</button>
                          <button v-if="entry.request" @click="copyServiceCall(entry)">Copy as service call</button>
                        </div>
                      </div>
                      <div class="panel">
                        <div class="muted">What each tablet did</div>
                        <ol class="plain timeline">
                          <li v-for="column in columns.filter(tablet => deliveryOf(entry, tablet.deviceId))" :key="column.deviceId">
                            <span class="muted tablet">{{ column.name }}</span>
                            <span :class="'tone-' + statusCell(entry, column.deviceId).tone">{{ timeline(deliveryOf(entry, column.deviceId)!) }}</span>
                          </li>
                          <li v-if="!entry.deliveries?.length" class="muted">No tablet was sent this.</li>
                        </ol>
                      </div>
                    </div>
                  </td>
                </tr>
              </template>
            </tbody>
          </table>
        </div>
      </div>

      <aside v-if="settingsOpen || (loaded && !allEntries.length)" id="notification-settings" class="card settings" aria-label="Notification settings">
        <h2>Settings</h2>
        <label class="field">
          <span class="muted">Keep notifications for</span>
          <select :value="settings.retentionDays" @change="saveSettings({ retentionDays: Number(($event.target as HTMLSelectElement).value) })">
            <option v-for="days in RETENTION_CHOICES" :key="days" :value="days">{{ itemCount(days, 'day') }}</option>
          </select>
        </label>
        <label class="check">
          <input type="checkbox" :checked="settings.logAnnouncements" @change="saveSettings({ logAnnouncements: ($event.target as HTMLInputElement).checked })" />
          <span><span>Log spoken announcements</span><small>Text to speech and announcements, not music</small></span>
        </label>
        <label class="check">
          <input type="checkbox" :checked="settings.showPullTab" @change="saveSettings({ showPullTab: ($event.target as HTMLInputElement).checked })" />
          <span><span>Show the pull tab on tablets</span><small>The unread count at the top edge; a swipe down opens the shade</small></span>
        </label>
        <fieldset class="shade-tablets" :disabled="!settings.showPullTab">
          <legend class="muted">Tablets with the shade</legend>
          <label v-for="player in tablets" :key="player.deviceId" class="check">
            <input type="checkbox" :checked="hasShade(player.deviceId)" @change="toggleShade(player.deviceId, ($event.target as HTMLInputElement).checked)" />
            <span>{{ player.name }}</span>
          </label>
          <p v-if="!tablets.length" class="muted">No paired tablets yet.</p>
          <small class="muted">Tablets need player app with the shade; older apps keep banners and alerts only.</small>
        </fieldset>
        <button class="danger" :disabled="!allEntries.length" @click="clearLog"><MdiIcon name="delete-outline" :size="18" /> Clear the log</button>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.notifications { --warning: #ffb454; --good: #9fdcae; --waiting: #ffcf8a; --bad: #ffb3ae; display: flex; flex-direction: column; gap: 18px; }
.stats { display: flex; flex-wrap: wrap; gap: 12px; }
.stat { flex: 1 1 200px; background: var(--card); border-radius: 12px; padding: 16px 18px; display: flex; flex-direction: column; gap: 4px; }
.stat span { color: var(--muted); }
.stat strong { font-size: 22px; font-weight: 400; }
.stat strong.bad { color: var(--danger); }
.stat strong.waiting { color: var(--waiting); }
.layout { display: flex; flex-wrap: wrap; gap: 20px; align-items: flex-start; }
.log { flex: 999 1 560px; min-width: 0; display: flex; flex-direction: column; gap: 14px; }
.filters { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; }
.filters select { padding: 9px 12px; }
.search { display: flex; align-items: center; gap: 8px; background: #242527; border: 1px solid #4c4e52; border-radius: 7px; padding: 0 12px; flex: 1 1 260px; max-width: 360px; color: var(--muted); }
.search input { border: 0; background: none; padding: 9px 0; flex: 1; outline: none; }
.table-wrap { border-radius: 12px; overflow-x: auto; }
table { width: 100%; border-collapse: collapse; min-width: 900px; }
th { font-weight: 500; color: var(--muted); text-align: left; padding: 10px 14px; border-bottom: 1px solid var(--line); white-space: nowrap; }
td { padding: 14px; border-bottom: 1px solid #2c2d31; vertical-align: top; }
tr.open { background: #2b2121; }
tr.entry.expanded td { border-bottom: 0; }
.time { color: var(--muted); white-space: nowrap; }
.dashboard .row-toggle { all: unset; display: flex; gap: 8px; align-items: center; cursor: pointer; }
.dashboard .row-toggle:focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; border-radius: 4px; }
.row-toggle strong { font-weight: 500; }
.level-dot { width: 8px; height: 8px; border-radius: 50%; flex: none; }
.muted { color: var(--muted); }
.line { margin-top: 3px; max-width: 420px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.tone-good { color: var(--good); }
.tone-waiting { color: var(--waiting); }
.tone-bad { color: var(--bad); }
.tone-none { color: #9a9ca1; }
.dashboard button.small { padding: 6px 10px; min-height: 0; white-space: nowrap; }
.detail td { padding: 4px 14px 20px; }
.detail-panels { display: flex; flex-wrap: wrap; gap: 20px; }
.panel { flex: 1 1 420px; background: #1b1c1e; border-radius: 10px; padding: 18px; display: flex; flex-direction: column; gap: 10px; }
.message { font-size: 16px; }
.chips { display: flex; flex-wrap: wrap; gap: 8px; }
.chip { font-size: 13px; padding: 4px 10px; border-radius: 999px; background: #2a2b2e; color: #d6d7da; }
.chip.level-danger { background: #3a2424; color: var(--bad); }
.chip.level-warning { background: #3a3124; color: var(--waiting); }
.plain { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 6px; }
.timeline { gap: 12px; }
.timeline li { display: flex; gap: 12px; }
.timeline .tablet { width: 96px; flex: none; }
.row { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 8px; }
.empty-log { padding: 56px 32px; display: flex; flex-direction: column; align-items: center; gap: 14px; text-align: center; border-radius: 12px; }
.empty-log h2 { margin: 0; font-size: 22px; font-weight: 500; }
.empty-log p { margin: 0; max-width: 520px; color: var(--muted); font-size: 15px; line-height: 1.5; }
.empty-icon { width: 64px; height: 64px; border-radius: 50%; background: #2a2b2e; color: var(--muted); display: flex; align-items: center; justify-content: center; }
.settings { flex: 1 1 300px; max-width: 380px; border-radius: 12px; padding: 20px; display: flex; flex-direction: column; gap: 18px; }
.settings h2 { margin: 0; font-size: 17px; font-weight: 500; }
.field { display: flex; flex-direction: column; gap: 6px; }
.field select { padding: 9px 12px; }
.check { display: flex; gap: 10px; align-items: flex-start; }
.check small { display: block; color: var(--muted); margin-top: 2px; }
.shade-tablets { border: 0; border-top: 1px solid var(--line); margin: 0; padding: 16px 0 0; display: flex; flex-direction: column; gap: 8px; }
.shade-tablets legend { padding: 0; float: left; width: 100%; margin-bottom: 8px; }
</style>
