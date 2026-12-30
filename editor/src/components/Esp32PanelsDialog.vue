<script setup lang="ts">
// Small ESP32 boards that show a screen: find one on the network or add it by its address, pair it with the code it shows, and remove it.
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { api } from '../api'
import {
  calibrationButtons,
  calibrationMessage,
  canAskForCode,
  codeDigits,
  hasOtherShape,
  panelMessage,
  panelsToAdd,
  ROTATIONS,
  rotationName,
  type Esp32PanelStatus,
  type FoundEsp32Panel,
} from '../model/esp32Panel'
import { state } from '../store'
import MdiIcon from './MdiIcon.vue'

const POLL_MS = 1000
const NEW_PANEL_URL = 'https://github.com/Shaffer-Softworks/remote-screens/blob/main/addon/DOCS.md#esp32-panels'

const emit = defineEmits<{ close: [] }>()
const dialog = ref<HTMLDialogElement>()
const panels = ref<Esp32PanelStatus[]>([])
/** What the last search found, or null when it failed or an older add-on cannot search. */
const found = ref<FoundEsp32Panel[] | null>([])
const searching = ref(false)
const choices = computed(() => panelsToAdd(found.value ?? [], panels.value))
const screens = computed(() => state.layout?.screens ?? [])
const address = ref('')
const name = ref('')
const screenId = ref(screens.value[0]?.id ?? '')
/** What somebody types for each panel, by device id. */
const codes = ref<Record<string, string>>({})
const busy = ref(false)
const error = ref('')
let trigger: HTMLElement | null = null
let polling: ReturnType<typeof setInterval> | undefined

onMounted(() => {
  trigger = document.activeElement instanceof HTMLElement ? document.activeElement : null
  dialog.value?.showModal()
  void refresh()
  void search()
  polling = setInterval(refresh, POLL_MS)
})

onBeforeUnmount(() => {
  clearInterval(polling)
  dialog.value?.close()
  trigger?.focus()
})

async function refresh(): Promise<void> {
  try {
    panels.value = await api.esp32Panels()
  } catch {
    // the next poll tries again
  }
}

async function search(): Promise<void> {
  if (searching.value) return
  searching.value = true
  try {
    found.value = await api.findEsp32Panels()
  } catch {
    found.value = null
  } finally {
    searching.value = false
  }
}

/** Runs one request at a time and shows why it was refused. */
async function run(action: () => Promise<unknown>): Promise<boolean> {
  if (busy.value) return false
  busy.value = true
  error.value = ''
  try {
    await action()
    await refresh()
    return true
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : 'That did not work.'
    return false
  } finally {
    busy.value = false
  }
}

async function add(): Promise<void> {
  const added = await run(() => api.addEsp32Panel(address.value.trim(), name.value.trim(), screenId.value))
  if (!added) return
  address.value = ''
  name.value = ''
}

async function showCode(panel: Esp32PanelStatus): Promise<void> {
  await run(() => api.pairEsp32Panel(panel.deviceId))
}

async function sendCode(panel: Esp32PanelStatus): Promise<void> {
  const code = codes.value[panel.deviceId] ?? ''
  delete codes.value[panel.deviceId]
  await run(() => api.typeEsp32PanelCode(panel.deviceId, code))
}

async function rotate(panel: Esp32PanelStatus, event: Event): Promise<void> {
  const list = event.target as HTMLSelectElement
  const turned = await run(() => api.rotateEsp32Panel(panel.deviceId, Number(list.value)))
  // A refused choice must not stay on show.
  if (!turned) list.value = String(panel.rotation ?? 0)
}

async function calibrate(panel: Esp32PanelStatus): Promise<void> {
  await run(() => api.calibrateEsp32Panel(panel.deviceId))
}

async function stopCalibration(panel: Esp32PanelStatus): Promise<void> {
  await run(() => api.stopEsp32PanelCalibration(panel.deviceId))
}

async function resetCalibration(panel: Esp32PanelStatus): Promise<void> {
  await run(() => api.resetEsp32PanelCalibration(panel.deviceId))
}

/** The screen it shows, when that was designed for a page of the other shape. */
function misfit(panel: Esp32PanelStatus): string | undefined {
  const player = state.players.find(entry => entry.deviceId === panel.deviceId)
  const screen = screens.value.find(entry => entry.id === player?.screenId)
  return hasOtherShape(player, screen) ? screen?.name : undefined
}

async function remove(panel: Esp32PanelStatus): Promise<void> {
  if (!confirm(`Remove ${panel.name}? Its key is deleted, so it has to be reset and paired again.`)) return
  await run(() => api.removeEsp32Panel(panel.deviceId))
  state.players = await api.players().catch(() => state.players)
}
</script>

<template>
  <dialog ref="dialog" class="esp32-dialog" aria-labelledby="esp32-title" @cancel.prevent="emit('close')">
    <div class="content">
      <div class="row">
        <MdiIcon name="monitor-small" :size="22" />
        <h2 id="esp32-title" class="grow">ESP32 panels</h2>
        <button class="icon quiet" aria-label="Close ESP32 panels" @click="emit('close')">
          <MdiIcon name="close" :size="18" />
        </button>
      </div>
      <p class="muted">
        A small ESP32 touchscreen with the Remote Screens firmware can show a screen too. The add-on
        draws the pages for it.
        <a :href="NEW_PANEL_URL" target="_blank" rel="noreferrer">New panel? Put the firmware on it</a>
      </p>

      <ul v-if="panels.length" class="panels">
        <li v-for="panel in panels" :key="panel.deviceId" class="panel">
          <div class="row">
            <div class="grow">
              <strong>{{ panel.name }}</strong>
              <small class="muted">{{ panel.address }}</small>
            </div>
            <button
              v-if="canAskForCode(panel)"
              :disabled="busy || panel.state === 'wait'"
              @click="showCode(panel)"
            >
              Show a code
            </button>
            <label class="rotation">
              Rotation
              <select :value="panel.rotation ?? 0" :disabled="busy" @change="rotate(panel, $event)">
                <option v-for="degrees in ROTATIONS" :key="degrees" :value="degrees">{{ rotationName(degrees, panel) }}</option>
              </select>
            </label>
            <button class="danger" :disabled="busy" @click="remove(panel)">Remove</button>
          </div>
          <p role="status">{{ panelMessage(panel) }}</p>
          <div v-if="calibrationButtons(panel).length" class="row">
            <p class="grow" role="status">{{ calibrationMessage(panel) }}</p>
            <button
              v-if="calibrationButtons(panel).includes('calibrate')"
              :disabled="busy"
              :aria-label="`Calibrate touch on ${panel.name}`"
              @click="calibrate(panel)"
            >
              Calibrate touch
            </button>
            <button
              v-if="calibrationButtons(panel).includes('reset')"
              :disabled="busy"
              :aria-label="`Reset touch on ${panel.name}`"
              @click="resetCalibration(panel)"
            >
              Reset touch
            </button>
            <button
              v-if="calibrationButtons(panel).includes('stop')"
              :disabled="busy"
              :aria-label="`Stop calibrating ${panel.name}`"
              @click="stopCalibration(panel)"
            >
              Stop
            </button>
          </div>
          <p v-if="misfit(panel)" class="misfit">
            The screen {{ misfit(panel) }} was designed for the other shape, so parts of it may not fit. Turn
            the panel, or choose or resize a screen.
          </p>
          <form v-if="panel.state === 'waiting_for_code'" class="row" @submit.prevent="sendCode(panel)">
            <input
              class="code"
              :value="codes[panel.deviceId] ?? ''"
              :aria-label="`Code on ${panel.name}`"
              inputmode="numeric"
              autocomplete="off"
              placeholder="000000"
              @input="codes[panel.deviceId] = codeDigits(($event.target as HTMLInputElement).value)"
            />
            <button class="primary" :disabled="busy || (codes[panel.deviceId] ?? '').length !== 6">Pair</button>
          </form>
        </li>
      </ul>

      <p v-if="panels.length" class="muted">
        Rotation turns the page to the right. Messages that the panel draws itself, such as its pairing
        code, turn too once its firmware is up to date.
      </p>
      <p v-if="panels.some(panel => panel.calibrated !== undefined)" class="muted">
        Calibrate touch if taps land next to what you tap.
      </p>

      <form class="add" @submit.prevent="add">
        <div class="row">
          <h3 class="grow">Add a panel</h3>
          <button type="button" :disabled="searching" @click="search">Look again</button>
        </div>
        <p role="status" class="muted">
          <template v-if="searching">Looking for panels on your network…</template>
          <template v-else-if="choices.length">
            Found on your network. Choose the one whose address is on its screen.
          </template>
          <template v-else>No new panels found. Type the address that the panel shows.</template>
        </p>
        <ul v-if="choices.length" class="found" aria-label="Panels on your network">
          <li v-for="choice in choices" :key="choice.name">
            <button
              type="button"
              class="choice"
              :aria-pressed="address.trim() === choice.address"
              @click="address = choice.address"
            >
              <strong>{{ choice.address }}</strong>
              <small class="muted">{{ choice.board }} · {{ choice.name }}</small>
            </button>
          </li>
        </ul>
        <div class="row fields">
          <label class="field grow">
            Panel address
            <input v-model="address" required placeholder="192.168.1.50" autocomplete="off" />
          </label>
          <label class="field grow">
            Name (optional)
            <input v-model="name" maxlength="60" placeholder="Porch" autocomplete="off" />
          </label>
          <label class="field grow">
            Screen to show
            <select v-model="screenId" required :disabled="!screens.length">
              <option v-if="!screens.length" value="">Create a screen first</option>
              <option v-for="entry in screens" :key="entry.id" :value="entry.id">{{ entry.name }}</option>
            </select>
          </label>
          <button class="primary" :disabled="busy || !screens.length">Add</button>
        </div>
      </form>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
    </div>
  </dialog>
</template>

<style scoped>
.esp32-dialog {
  width: min(760px, calc(100vw - 32px));
  max-height: calc(100dvh - 48px);
  overflow: auto;
  padding: 24px;
}

.esp32-dialog::backdrop {
  background: rgb(0 0 0 / 65%);
}

.content,
.add {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.content p {
  margin: 0;
}

.panels {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.panel {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 14px;
  border: 1px solid var(--line);
  border-radius: 10px;
}

.panel small {
  display: block;
}

.found {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin: 0;
  padding: 0;
  list-style: none;
}

/* The home page has a button style of its own, which a class alone does not beat. */
.found button.choice {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  height: auto;
  padding: 10px 14px;
  text-align: left;
}

.found button.choice[aria-pressed='true'] {
  border-color: var(--accent);
  box-shadow: inset 0 0 0 1px var(--accent);
}

.rotation {
  display: flex;
  align-items: center;
  gap: 8px;
}

.rotation select {
  width: auto;
}

.misfit {
  color: var(--warning);
}

.code {
  width: 9em;
  font-family: ui-monospace, monospace;
  font-size: 20px;
  letter-spacing: 0.08em;
}

.fields {
  flex-wrap: wrap;
  align-items: flex-end;
}

.error {
  color: var(--danger);
}

button.quiet {
  color: var(--muted);
  border-color: transparent;
  background: transparent;
}
</style>
