<script setup lang="ts">
// The tablets on the wall: pair one, see which screen each shows, and give it another.
import { draggedTablet, tabletState } from '../../model/stage'
import type { PlayerStatus, Screen } from '../../model/types'
import { state } from '../../store'
import MdiIcon from '../MdiIcon.vue'
import ScreenPreview from '../ScreenPreview.vue'
import type { useScreenDashboard } from '../useScreenDashboard'

const props = defineProps<{
  dashboard: ReturnType<typeof useScreenDashboard>
}>()
const emit = defineEmits<{ openScreen: [screen: Screen]; showTools: [] }>()

// The dashboard is made once by StageView and never replaced.
const {
  screens,
  waiting,
  adopted,
  assign,
  adopt,
  move,
  rename,
  identify,
  forget,
  status,
  screenName,
  infoDeviceId,
  enrolling,
  esp32PanelsOpen,
  notifyTablet,
} = props.dashboard

const shownScreen = (player: PlayerStatus) =>
  screens.value.find(entry => entry.id === player.screenId)

/** The screen a waiting tablet gets: the one chosen for it, or else the first. */
const chosenFor = (player: PlayerStatus) =>
  assign.value[player.deviceId] || screens.value[0]?.id || ''

function pair(player: PlayerStatus): void {
  assign.value[player.deviceId] = chosenFor(player)
  void adopt(player)
}

function drag(event: DragEvent, player: PlayerStatus): void {
  event.dataTransfer?.setData('text/plain', player.name)
  draggedTablet.value = player
}

function kioskNote(player: PlayerStatus): string {
  if (player.kiosk !== 'locked' && player.kiosk !== 'pinned') return ''
  return player.online ? `Kiosk ${player.kiosk}` : `Last reported: kiosk ${player.kiosk}`
}
</script>

<template>
  <main class="tablets" aria-label="Tablets">
    <header class="intro">
      <div class="grow">
        <h1>Tablets</h1>
        <p class="muted">
          Each tablet on your wall shows one screen. Choose it here, or drag a tablet onto a screen
          below.
        </p>
      </div>
      <button aria-haspopup="dialog" :aria-expanded="enrolling" @click="enrolling = true">
        <MdiIcon name="qrcode-scan" :size="18" /> Enroll a tablet
      </button>
      <button
        v-if="state.info?.esp32Panels"
        aria-haspopup="dialog"
        :aria-expanded="esp32PanelsOpen"
        @click="esp32PanelsOpen = true"
      >
        <MdiIcon name="monitor-small" :size="18" /> ESP32 panels
      </button>
    </header>
    <section v-for="player in waiting" :key="player.deviceId" class="pairing">
      <strong>{{ player.name }} wants to pair</strong>
      <small class="muted">{{ player.widthDp }} × {{ player.heightDp }} dp</small>
      <p class="code">
        <span>Check that its code is</span><strong>{{ player.pairingCode ?? '—' }}</strong>
      </p>
      <label class="field">
        Screen to show
        <select
          :value="chosenFor(player)"
          :disabled="!screens.length"
          @change="assign[player.deviceId] = ($event.target as HTMLSelectElement).value"
        >
          <option v-if="!screens.length" value="">Create a screen first</option>
          <option v-for="entry in screens" :key="entry.id" :value="entry.id">{{ entry.name }}</option>
        </select>
      </label>
      <button class="primary" :disabled="!screens.length" @click="pair(player)">Pair</button>
    </section>

    <section v-if="adopted.length" class="cards">
      <article
        v-for="player in adopted"
        :key="player.deviceId"
        class="tablet"
        draggable="true"
        title="Drag onto a screen below to show it on this tablet"
        @dragstart="drag($event, player)"
        @dragend="draggedTablet = null"
      >
        <header>
          <MdiIcon :name="player.panel ? 'monitor-small' : 'tablet'" :size="20" />
          <h2>{{ player.name }}</h2>
          <MdiIcon
            v-if="kioskNote(player)"
            :name="player.kiosk === 'locked' ? 'lock' : 'pin'"
            :size="15"
            role="img"
            :aria-label="kioskNote(player)"
          />
        </header>
        <small class="state muted">
          <span class="tablet-dot" :class="tabletState(player)" />
          {{ status(player)
          }}<template v-if="player.battery != null">
            · {{ player.battery }}%{{ player.charging ? ', charging' : '' }}</template
          >
          · {{ player.widthDp }} × {{ player.heightDp }} dp
        </small>
        <div class="showing">
          <button
            v-if="shownScreen(player)"
            class="picture"
            :aria-label="`Edit the screen ${shownScreen(player)!.name}`"
            title="Edit this screen"
            @click="emit('openScreen', shownScreen(player)!)"
          >
            <ScreenPreview
              :screen="shownScreen(player)!"
              :device="{ w: player.widthDp, h: player.heightDp }"
            />
          </button>
          <label class="field">
            Shows the screen
            <select
              :value="player.screenId"
              @change="move(player, ($event.target as HTMLSelectElement).value)"
            >
              <option v-for="entry in screens" :key="entry.id" :value="entry.id">
                {{ entry.name }}
              </option>
              <option v-if="!shownScreen(player)" :value="player.screenId">
                {{ screenName(player.screenId) }}
              </option>
            </select>
          </label>
        </div>
        <div class="actions">
          <button
            v-if="!player.panel"
            :disabled="!player.online"
            title="Flash this tablet's name on its display"
            @click="identify(player)"
          >
            Identify
          </button>
          <button v-if="!player.panel" @click="notifyTablet(player)">Notify</button>
          <button
            v-if="player.panel && state.info?.esp32Panels"
            aria-haspopup="dialog"
            @click="esp32PanelsOpen = true"
          >
            Rotate
          </button>
          <button @click="infoDeviceId = player.deviceId">Details</button>
          <button @click="rename(player)">Rename</button>
          <button class="danger" @click="forget(player)">Unpair</button>
        </div>
      </article>
    </section>
    <p v-if="!adopted.length" class="muted note">
      No paired tablets yet. Enroll one, or get the player app in
      <button class="link" @click="emit('showTools')">Tools</button>.
    </p>
  </main>
</template>

<style scoped>
.tablets {
  flex: 1;
  min-height: 0;
  overflow: hidden auto;
  display: flex;
  flex-direction: column;
  gap: 20px;
  padding: 20px 24px;
  scrollbar-width: thin;
  scrollbar-color: #4c4e52 transparent;
}

.tablets > * {
  flex: none;
}

.intro {
  display: flex;
  align-items: flex-start;
  gap: 16px;
}

.intro button {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  white-space: nowrap;
}

.intro h1 {
  font-size: 24px;
}

.intro p {
  margin: 4px 0 0;
}

h2 {
  font-size: 15px;
}

.note {
  margin: 0;
}

.pairing {
  display: flex;
  flex-direction: column;
  gap: 10px;
  max-width: 400px;
  padding: 14px;
  border-radius: 10px;
  background: #1b2a3a;
}

.code {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 0;
}

.code strong {
  font-family: ui-monospace, monospace;
  font-size: 20px;
  letter-spacing: 0.08em;
}

.cards {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(350px, 1fr));
  gap: 12px;
}

.tablet {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 14px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--card);
  cursor: grab;
}

.tablet header {
  display: flex;
  align-items: center;
  gap: 8px;
}

.tablet h2 {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.state {
  display: flex;
  align-items: center;
  gap: 6px;
}

.tablet-dot {
  flex: none;
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: #9da0a5;
}

.tablet-dot.online {
  background: #94efbd;
}

.tablet-dot.standby {
  background: #ffe18c;
}

.showing {
  display: flex;
  align-items: center;
  gap: 14px;
}

.showing .field {
  flex: 1;
  min-width: 0;
}

.picture {
  flex: none;
  width: 132px;
  height: 84px;
  padding: 0;
  overflow: hidden;
  border-color: transparent;
  background: transparent;
}

.picture :deep(.screen-preview) {
  height: 100%;
  pointer-events: none;
}

.actions {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.actions button {
  padding: 5px 10px;
}

.link {
  padding: 0;
  border: 0;
  background: transparent;
  color: #86bbff;
  text-decoration: underline;
}
</style>
