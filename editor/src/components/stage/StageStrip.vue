<script setup lang="ts">
// Every screen along the bottom. The open one shows all its pages; the rest show their home page.
import { nextTick, ref, watch } from 'vue'
import { draggedTablet, tabletState } from '../../model/stage'
import type { PlayerStatus, Screen } from '../../model/types'
import { previewDevice, previewPage } from '../../model/screenPreview'
import { playersOf, state } from '../../store'
import MdiIcon from '../MdiIcon.vue'
import ScreenPreview from '../ScreenPreview.vue'
import type { NewPageKind } from '../../model/starterPages'
import StarterPagePicker from '../StarterPagePicker.vue'

const props = defineProps<{
  screens: Screen[]
  /** The open screen as it is being edited, or null to show every screen by its home page. */
  open: Screen | null
  openPageId?: string
  creating: boolean
  statusOf: (player: PlayerStatus) => string
}>()
const emit = defineEmits<{
  openScreen: [screen: Screen]
  openPage: [pageId: string]
  addPage: [kind: NewPageKind]
  assign: [player: PlayerStatus, screenId: string]
  create: []
  import: []
}>()

const THUMB_HEIGHT = 74
const shown = (screen: Screen) => (screen.id === props.open?.id ? props.open : screen)
const pagesOf = (screen: Screen) =>
  screen.id === props.open?.id ? props.open.pages : [previewPage(screen)]
function thumbStyle(screen: Screen): Record<string, string> {
  const device = previewDevice(screen, state.players)
  return { width: `${Math.round((THUMB_HEIGHT * device.w) / device.h)}px`, height: `${THUMB_HEIGHT}px` }
}

function pick(screen: Screen, pageId?: string): void {
  if (screen.id !== props.open?.id) emit('openScreen', screen)
  else if (pageId) emit('openPage', pageId)
}

/** The screen a dragged tablet is over. */
const hoverId = ref<string | null>(null)
watch(draggedTablet, player => {
  if (!player) hoverId.value = null
})
function over(event: DragEvent, screen: Screen): void {
  if (!draggedTablet.value || draggedTablet.value.screenId === screen.id) return
  event.preventDefault()
  hoverId.value = screen.id
}
function drop(screen: Screen): void {
  const player = draggedTablet.value
  draggedTablet.value = null
  if (player) emit('assign', player, screen.id)
}

/** Names the tablet on a screen; with several, the first and how many more. */
function tabletsLabel(screen: Screen): string {
  const [first, ...others] = playersOf(screen.id)
  if (!first) return 'No tablet'
  return others.length ? `${first.name} +${others.length}` : first.name
}

const strip = ref<HTMLElement>()
watch(
  () => [props.open?.id, props.openPageId],
  async () => {
    await nextTick()
    strip.value
      ?.querySelector('[aria-current="true"]')
      ?.scrollIntoView({ block: 'nearest', inline: 'nearest' })
  },
  { immediate: true },
)
</script>

<template>
  <nav class="strip" aria-label="Screens and their pages">
    <div ref="strip" class="groups">
      <div
        v-for="entry in screens"
        :key="entry.id"
        class="group"
        :class="{ open: entry.id === open?.id, target: hoverId === entry.id }"
        @dragover="over($event, entry)"
        @dragleave.self="hoverId = null"
        @drop.prevent="drop(entry)"
      >
        <button class="title" :aria-expanded="entry.id === open?.id" @click="pick(entry)">
          <span class="text">{{ shown(entry).name }}</span>
          <MdiIcon class="tablet-icon" name="tablet" :size="13" />
          <span
            v-for="player in playersOf(entry.id)"
            :key="player.deviceId"
            class="tablet-dot"
            :class="tabletState(player)"
            role="img"
            :aria-label="`${player.name}: ${statusOf(player)}`"
            :title="`${player.name}: ${statusOf(player)}`"
          />
          <small class="muted text">{{ tabletsLabel(entry) }}</small>
        </button>
        <div class="thumbs">
          <div
            v-for="(page, index) in pagesOf(entry)"
            :key="page?.id ?? index"
            class="thumb"
            :class="{ on: entry.id === open?.id && page?.id === openPageId }"
          >
            <div class="picture" :style="thumbStyle(shown(entry))">
              <ScreenPreview :screen="shown(entry)" :page-id="page?.id" />
            </div>
            <small v-if="entry.id === open?.id">{{ page.title }}</small>
            <button
              class="cover"
              :aria-label="entry.id === open?.id ? `Open page ${page.title}` : `Open ${entry.name}`"
              :aria-current="entry.id === open?.id && page?.id === openPageId ? 'true' : undefined"
              @click="pick(entry, page?.id)"
            />
          </div>
          <div v-if="entry.id === open?.id" class="add-page" role="group" aria-label="Add a page">
            <button title="Add a grid page" @click="emit('addPage', 'grid')">
              <MdiIcon name="view-grid-plus-outline" :size="16" /> Grid page
            </button>
            <button title="Add a free-form page" @click="emit('addPage', 'free')">
              <MdiIcon name="vector-square" :size="16" /> Free-form
            </button>
            <StarterPagePicker @pick="kind => emit('addPage', kind)" />
          </div>
        </div>
      </div>
    </div>
    <div class="new">
      <button class="primary" :aria-expanded="creating" @click="emit('create')">
        <MdiIcon name="plus" :size="18" /> New screen
      </button>
      <button title="Add a screen from a file" @click="emit('import')">
        <MdiIcon name="download" :size="18" /> Import
      </button>
    </div>
  </nav>
</template>

<style scoped>
.strip {
  flex: none;
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 8px 16px;
  border-top: 1px solid var(--line);
  background: #191a1c;
}

.groups {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: stretch;
  gap: 4px;
  overflow-x: auto;
  scrollbar-width: thin;
  scrollbar-color: #4c4e52 transparent;
}

.group {
  flex: none;
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 6px 8px;
  border-radius: 10px;
}

.group.open {
  background: #26282b;
}

.group.target {
  background: #203853;
  box-shadow: inset 0 0 0 2px var(--accent);
}

.title {
  display: flex;
  align-items: center;
  gap: 6px;
  max-width: 260px;
  padding: 0 2px;
  border: 0;
  background: transparent;
  color: var(--muted);
  font-size: 13px;
  font-weight: 500;
}

.title:hover,
.open .title {
  color: var(--ink);
}

.tablet-icon {
  flex: none;
  margin-left: 4px;
  color: var(--muted);
}

.title small {
  font-weight: 400;
}

.text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tablet-dot {
  flex: none;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #9da0a5;
}

.tablet-dot.online {
  background: #94efbd;
}

.tablet-dot.standby {
  background: #ffe18c;
}

.thumbs {
  display: flex;
  align-items: flex-start;
  gap: 8px;
}

.thumb {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}

.picture {
  border-radius: 8px;
  overflow: hidden;
}

.thumb.on .picture {
  outline: 2px solid var(--accent);
  outline-offset: 1px;
}

.picture :deep(.screen-preview) {
  height: 100%;
}

.thumb small {
  max-width: 120px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--muted);
}

.thumb.on small {
  color: var(--ink);
}

.cover {
  position: absolute;
  inset: 0;
  width: 100%;
  border-color: transparent;
  background: transparent;
}

.add-page,
.new {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.add-page button,
.new button {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  white-space: nowrap;
}

.add-page button {
  height: 34px;
  padding: 0 10px;
  border-style: dashed;
  background: transparent;
  font-size: 12px;
}
</style>
