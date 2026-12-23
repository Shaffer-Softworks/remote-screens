<script setup lang="ts">
// The tablets, beside the open screen: pair one, see which show this screen, and move the others here.
import { computed } from 'vue'
import { playerReleaseUrl } from '../../model/playerRelease'
import { draggedTablet, tabletState } from '../../model/stage'
import type { PlayerStatus, Screen } from '../../model/types'
import { state } from '../../store'
import AdbPanel from '../AdbPanel.vue'
import BootAnimationPanel from '../BootAnimationPanel.vue'
import IntercomDesk from '../IntercomDesk.vue'
import MdiIcon from '../MdiIcon.vue'
import type { useScreenDashboard } from '../useScreenDashboard'

const props = defineProps<{
  dashboard: ReturnType<typeof useScreenDashboard>
  /** The open screen, or null when there is none yet. */
  screen: Screen | null
}>()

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
  menu,
  status,
  screenName,
  infoDeviceId,
  intercomOpen,
  adbOpen,
  enrolling,
  notificationTargets,
  notifyTablet,
} = props.dashboard

const groups = computed(() => {
  const isHere = (player: PlayerStatus) => player.screenId === props.screen?.id
  const here = { isHere: true, title: `Showing ${props.screen?.name}`, tablets: adopted.value.filter(isHere) }
  const others = adopted.value.filter(player => !isHere(player))
  return [
    ...(props.screen ? [here] : []),
    ...(others.length ? [{ isHere: false, title: 'Other tablets', tablets: others }] : []),
  ]
})

/** The screen a waiting tablet gets: the one chosen for it, or else the open one. */
const chosenFor = (player: PlayerStatus) =>
  assign.value[player.deviceId] || props.screen?.id || screens.value[0]?.id || ''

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
  <div class="tablets">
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

    <section v-for="group in groups" :key="group.title">
      <h2>{{ group.title }}</h2>
      <p v-if="!group.tablets.length" class="muted note">No tablet shows this screen yet.</p>
      <article
        v-for="player in group.tablets"
        :key="player.deviceId"
        class="tablet"
        draggable="true"
        title="Drag onto a screen below to show it there"
        @dragstart="drag($event, player)"
        @dragend="draggedTablet = null"
      >
        <div class="line">
          <span class="tablet-dot" :class="tabletState(player)" />
          <button
            class="tablet-name"
            :aria-expanded="menu === player.deviceId"
            @click.stop="menu = menu === player.deviceId ? null : player.deviceId"
          >
            <span>{{ player.name }}</span>
            <small class="muted">
              {{ status(player)
              }}<template v-if="player.battery != null">
                · {{ player.battery }}%{{ player.charging ? ', charging' : '' }}</template
              ><template v-if="!group.isHere"> · {{ screenName(player.screenId) }}</template>
            </small>
          </button>
          <MdiIcon
            v-if="kioskNote(player)"
            :name="player.kiosk === 'locked' ? 'lock' : 'pin'"
            :size="15"
            role="img"
            :aria-label="kioskNote(player)"
          />
          <button
            v-if="group.isHere"
            :disabled="!player.online"
            title="Flash this tablet's name on its display"
            @click="identify(player)"
          >
            Identify
          </button>
          <button v-else-if="screen" @click="move(player, screen.id)">Show here</button>
        </div>
        <div v-if="menu === player.deviceId" class="more" @click.stop>
          <small class="muted">
            {{ player.widthDp }} × {{ player.heightDp }} dp{{
              kioskNote(player) ? ` · ${kioskNote(player)}` : ''
            }}
          </small>
          <label class="field">
            Shows
            <select
              :value="player.screenId"
              @change="move(player, ($event.target as HTMLSelectElement).value)"
            >
              <option v-for="entry in screens" :key="entry.id" :value="entry.id">
                {{ entry.name }}
              </option>
              <option v-if="!screens.some(entry => entry.id === player.screenId)" :value="player.screenId">
                {{ screenName(player.screenId) }}
              </option>
            </select>
          </label>
          <div class="actions">
            <button @click="infoDeviceId = player.deviceId">Details</button>
            <button :disabled="!player.online" @click="identify(player)">Identify</button>
            <button @click="notifyTablet(player)">Notify</button>
            <button @click="rename(player)">Rename</button>
            <button class="danger" @click="forget(player)">Unpair</button>
          </div>
        </div>
      </article>
    </section>
    <p v-if="!adopted.length" class="muted note">
      No paired tablets yet. Install the player app on a tablet to get started.
    </p>

    <section>
      <h2>Tools</h2>
      <div class="tools">
        <button :aria-expanded="intercomOpen" @click="intercomOpen = !intercomOpen">
          <MdiIcon name="microphone-outline" :size="18" /> Intercom
        </button>
        <button :disabled="!adopted.length" @click="notificationTargets = []">
          <MdiIcon name="bell-outline" :size="18" /> Notify
        </button>
        <button :aria-expanded="adbOpen" @click="adbOpen = !adbOpen">
          <MdiIcon name="console" :size="18" /> ADB
        </button>
        <button aria-haspopup="dialog" :aria-expanded="enrolling" @click="enrolling = true">
          <MdiIcon name="qrcode-scan" :size="18" /> Enroll
        </button>
      </div>
      <a v-if="state.info?.playerApp" class="download" href="api/player.apk">
        Download the player app ({{ state.info.playerApp }})
      </a>
      <a
        v-else
        class="download"
        :href="playerReleaseUrl(state.info?.version)"
        target="_blank"
        rel="noopener"
      >
        Download the player app from GitHub
      </a>
    </section>
    <IntercomDesk v-if="intercomOpen" class="desk" />
    <AdbPanel v-if="adbOpen" />
    <BootAnimationPanel v-if="adbOpen" />
  </div>
</template>

<style scoped>
.tablets {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

h2 {
  margin-bottom: 8px;
  font-size: 15px;
}

.note {
  margin: 0;
}

.pairing {
  display: flex;
  flex-direction: column;
  gap: 10px;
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

.tablet {
  border-top: 1px solid var(--line);
  cursor: grab;
}

.line {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 0;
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

.tablet-name {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 0;
  border: 0;
  background: transparent;
  text-align: left;
  font-weight: 500;
}

.tablet-name:hover {
  color: #9acaff;
}

.tablet-name small {
  font-weight: 400;
}

.more {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 2px 0 14px 19px;
  cursor: default;
}

.actions {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.actions button {
  padding: 5px 10px;
}

.tools {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.tools button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
}

.tools button[aria-expanded='true'] {
  background: #203853;
  color: #9acaff;
}

.download {
  display: inline-block;
  margin-top: 12px;
  color: #86bbff;
}

/* A file input is wider than the panel on its own. */
.tablets :deep(.field:has(> input[type='file'])) {
  min-width: 0;
}

.tablets :deep(input[type='file']) {
  max-width: 100%;
}

/* The desk is made for a wide page; here its stations go under its keys. */
.desk {
  flex-direction: column;
  height: auto;
  flex: none;
  border-radius: 10px;
  overflow: hidden;
}

.desk :deep(.side) {
  flex: none;
  gap: 10px;
  padding: 16px;
}

.desk :deep(.side button) {
  width: 100%;
  height: 40px;
}

.desk :deep(.stations) {
  padding: 12px;
}

.desk :deep(.station) {
  min-height: 64px;
  padding: 0 12px;
}

.desk :deep(.station button) {
  width: 72px;
  height: 40px;
}
</style>
