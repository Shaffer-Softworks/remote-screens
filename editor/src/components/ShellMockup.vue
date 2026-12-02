<script setup lang="ts">
import { computed } from 'vue'
import { lightsRoomRows } from '../model/lightsOnCount'
import type { EntityInfo, Page, Screen } from '../model/types'
import { state } from '../store'
import MdiIcon from './MdiIcon.vue'

const props = defineProps<{
  screen: Screen
  page: Page
  device: { w: number; h: number }
  home: boolean
}>()

const RAIL_DP = 72
const HEADER_DP = 56
const MAX_ROOMS = 6
const MAX_DESTINATIONS = 8

const kind = computed(() => (props.screen.shell === 'dashboard' ? 'dashboard' : 'board'))
const pages = computed(() => props.screen.pages.filter(page => !page.hidden))
const destinations = computed(() => pages.value.slice(0, MAX_DESTINATIONS))
const rooms = computed(() => lightsRoomRows(state.areas, state.entities).slice(0, MAX_ROOMS))

const peopleHome = computed(
  () => state.entities.filter(entity => entity.domain === 'person' && entity.state === 'home').length,
)
const peopleLabel = computed(() =>
  peopleHome.value === 0 ? 'Nobody home' : `${peopleHome.value} home`,
)

function first(domain: string): EntityInfo | undefined {
  return state.entities.find(entity => entity.domain === domain)
}

const climate = computed(() => first('climate'))
const vacuum = computed(() => first('vacuum'))
const power = computed(() =>
  state.entities.find(entity => {
    const unit = entity.unit?.toLowerCase() ?? ''
    return entity.domain === 'sensor' && (unit === 'w' || unit === 'kw')
  }),
)
const lock = computed(() => {
  const locks = state.entities.filter(entity => entity.domain === 'lock')
  return locks.find(entity => entity.name.toLowerCase().includes('door')) ?? locks[0]
})
const light = computed(() => {
  const room = rooms.value[0]
  const inRoom = state.entities.find(
    entity => entity.domain === 'light' && room != null && entity.area === room.areaId,
  )
  return inRoom ?? first('light')
})

function reading(entity: EntityInfo | undefined, suffix: string): string {
  if (!entity) return '—'
  const unit = entity.unit ? ` ${entity.unit}` : suffix
  return `${entity.state}${unit}`
}

function pageIcon(page: Page): string {
  if (page.icon) return page.icon
  if (page.id === props.screen.homePage) return 'home'
  return 'view-dashboard'
}

const clock = computed(() => {
  const now = new Date()
  return {
    time: now.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }),
    day: now.toLocaleDateString([], { weekday: 'long' }),
  }
})
</script>

<template>
  <div class="shell" :style="{ width: `${device.w}px`, height: `${device.h}px` }">
    <aside v-if="kind === 'dashboard'" class="rail" :style="{ width: `${RAIL_DP}px` }">
      <span
        v-for="link in pages"
        :key="link.id"
        class="rail-icon"
        :class="{ on: link.id === page.id }"
      >
        <MdiIcon :name="pageIcon(link)" :size="26" />
      </span>
      <span class="grow" />
      <span class="rail-icon"><MdiIcon name="cog" :size="26" /></span>
    </aside>

    <header v-else class="board-head" :style="{ height: `${HEADER_DP}px` }">
      <strong>{{ screen.name }}</strong>
      <span class="grow" />
      <span class="soft">{{ peopleLabel }}</span>
      <span
        v-for="link in destinations"
        :key="link.id"
        class="rail-icon"
        :class="{ on: link.id === page.id }"
      >
        <MdiIcon :name="pageIcon(link)" :size="22" />
      </span>
    </header>

    <div
      v-if="home && kind === 'dashboard'"
      class="well"
      :style="{ left: `${RAIL_DP}px`, top: '0px', right: '0px', bottom: '0px' }"
    >
      <div class="hero-row">
        <div class="card hero">
          <strong>{{ rooms[0]?.name ?? 'Home' }}</strong>
          <span>{{ reading(climate, '°') }}</span>
          <span class="soft">{{ peopleLabel }}</span>
          <span class="soft">{{ reading(power, '') }}</span>
        </div>
        <div class="card rooms">
          <strong>Rooms</strong>
          <span
            v-for="(room, index) in rooms"
            :key="room.areaId"
            class="room"
            :class="{ on: index === 0 }"
            >{{ room.name }}</span
          >
        </div>
      </div>
      <div class="cards">
        <div class="card">
          <span class="soft">Vacuum</span>
          <MdiIcon name="robot-vacuum" :size="26" />
          <strong>{{ vacuum?.name ?? '—' }}</strong>
          <span class="soft">{{ vacuum?.state ?? '' }}</span>
        </div>
        <div class="card">
          <span class="soft">Climate</span>
          <MdiIcon name="thermostat" :size="26" />
          <strong>{{ climate?.name ?? '—' }}</strong>
          <span class="soft">{{ climate?.state ?? '' }}</span>
        </div>
        <div class="card">
          <span class="soft">{{ rooms[0]?.name ?? 'Light' }}</span>
          <MdiIcon name="lightbulb" :size="26" />
          <strong>{{ light?.name ?? '—' }}</strong>
          <span class="soft">{{ light?.state ?? '' }}</span>
        </div>
      </div>
    </div>

    <div
      v-else-if="home"
      class="well"
      :style="{ left: '0px', top: `${HEADER_DP}px`, right: '0px', bottom: '0px' }"
    >
      <div class="glance-row">
        <div class="card glance">
          <strong class="clock">{{ clock.time }}</strong>
          <span>{{ clock.day }}</span>
          <span class="soft">{{ peopleLabel }}</span>
        </div>
        <div class="card reading">
          <span class="soft">Climate</span>
          <strong class="figure">{{ reading(climate, '°') }}</strong>
          <span class="soft">Now</span>
        </div>
        <div class="card reading">
          <span class="soft">Power</span>
          <strong class="figure">{{ reading(power, '') }}</strong>
          <span class="soft">Now</span>
        </div>
      </div>
      <div class="board-row">
        <div class="destinations">
          <span
            v-for="link in destinations"
            :key="link.id"
            class="destination"
            :class="{ on: link.id === page.id }"
          >
            <MdiIcon :name="pageIcon(link)" :size="26" />
            <span>{{ link.title }}</span>
          </span>
        </div>
        <div class="card side">
          <span class="soft">Lighting</span>
          <MdiIcon name="lightbulb" :size="26" />
          <strong>{{ light?.name ?? '—' }}</strong>
          <span class="soft">{{ light?.state ?? '' }}</span>
        </div>
        <div class="card side">
          <span class="soft">Security</span>
          <MdiIcon name="lock" :size="26" />
          <strong>{{ lock?.name ?? '—' }}</strong>
          <span class="soft">{{ lock?.state ?? '' }}</span>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.shell {
  position: absolute;
  left: 0;
  top: 0;
  pointer-events: none;
  color: var(--rc-ink);
}

.rail,
.board-head {
  position: absolute;
  display: flex;
  align-items: center;
  z-index: 2;
}

.rail {
  left: 0;
  top: 0;
  bottom: 0;
  flex-direction: column;
  gap: 8px;
  padding: 12px 0;
  background: var(--rc-nav);
}

.board-head {
  left: 0;
  right: 0;
  top: 0;
  gap: 8px;
  padding: 0 12px;
  background: var(--rc-header);
}

.rail-icon {
  width: 40px;
  height: 40px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 12px;
}

.rail-icon.on {
  background: var(--rc-accent);
}

.grow {
  flex: 1;
}

.soft {
  color: var(--rc-ink-soft, var(--rc-ink));
  opacity: 0.8;
}

.well {
  position: absolute;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px;
  box-sizing: border-box;
}

.hero-row,
.glance-row,
.board-row,
.cards {
  display: flex;
  gap: 10px;
  min-height: 0;
}

.hero-row,
.glance-row {
  flex: 1.2;
}

.cards,
.board-row {
  flex: 0.8;
}

.card,
.destination {
  background: var(--rc-card);
  border-radius: 16px;
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.hero {
  flex: 1;
  justify-content: flex-end;
}

.rooms {
  width: 28%;
}

.room {
  padding: 8px 10px;
  border-radius: 12px;
}

.room.on,
.destination.on {
  background: var(--rc-accent);
}

.cards .card,
.reading,
.side {
  flex: 1;
}

.glance {
  flex: 1;
}

.clock,
.figure {
  font-size: 40px;
  font-weight: 500;
}

.destinations {
  flex: 2;
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 10px;
}

.destination {
  align-items: center;
  justify-content: center;
  text-align: center;
}
</style>
