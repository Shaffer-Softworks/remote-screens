<script setup lang="ts">
// The open screen in Stage: its toolbar, the page drawn large, the layers of a free-form page, and what the right
// panel shows for the tabs that are about this screen. The panel belongs to StageView, so those are teleported.
import { computed, onBeforeUnmount, onMounted, ref, toRef, watch } from 'vue'
import type { StageTab } from '../../model/stage'
import { pageWindow, pagesThatFit } from '../../model/stage'
import type { TileSource } from '../../model/types'
import ComponentPalette from '../ComponentPalette.vue'
import ComponentTree from '../ComponentTree.vue'
import DeviceSizePicker from '../DeviceSizePicker.vue'
import EntityLibrary from '../EntityLibrary.vue'
import GridSizeStepper from '../GridSizeStepper.vue'
import MdiIcon from '../MdiIcon.vue'
import MovedNote from '../MovedNote.vue'
import PagePanel from '../PagePanel.vue'
import ScreenPanel from '../ScreenPanel.vue'
import ScreenPreview from '../ScreenPreview.vue'
import SelectionFields from '../SelectionFields.vue'
import EditorCanvasSection from '../layouts/EditorCanvasSection.vue'
import { useScreenEditor } from '../useScreenEditor'
import ResizeGrips from './ResizeGrips.vue'
import ShowItAs from './ShowItAs.vue'
import StageToolbar from './StageToolbar.vue'

const props = defineProps<{
  tab: StageTab
  bigger: boolean
  /** Whether the Screens tab is on show. */
  active: boolean
  /** Where the right panel puts this screen's settings, as a selector. */
  panel: string
}>()
const emit = defineEmits<{
  'update:tab': [tab: StageTab]
  'update:bigger': [value: boolean]
  duplicate: []
  export: []
  remove: []
  showTablets: []
}>()

const {
  screen,
  page,
  pageId,
  free,
  selectedId,
  selected,
  selectedTiles,
  selectOnly,
  design,
  node,
  view,
  previewDark,
  sameTheme,
  chooseDarkTheme,
  canUndo,
  canRedo,
  undo,
  redo,
  carryOver,
  deviceKey,
  devices,
  device,
  pickDevice,
  customDpi,
  shownSize,
  setCustom,
  rotateCustom,
  moved,
  resize,
  add,
  moveTile,
  removeTile,
  addPage,
  convert,
  duplicatePage,
  deletePage,
  previewOn,
  preview,
  online,
  dirty,
  save,
} = useScreenEditor({
  active: toRef(props, 'active'),
  onShowSettings: panel => emit('update:tab', panel),
  onPick: () => emit('update:tab', 'selected'),
})

const groupTiles = computed(() =>
  free.value || selectedTiles.value.length < 2 ? [] : selectedTiles.value,
)
const hasSelection = computed(() => !!(node.value || selected.value))

function clearSelection(): void {
  selectOnly(null)
  design.select(null)
}

/** The empty cell that was clicked, where the next tile from the Add tab goes. */
const targetCell = ref<{ col: number; row: number } | null>(null)
watch([() => page.value.id, selectedId], () => (targetCell.value = null))

function pickCell(cell: { col: number; row: number }): void {
  targetCell.value = cell
  emit('update:tab', 'add')
}

function addFromLibrary(source: TileSource): void {
  add(source, targetCell.value ?? undefined)
  targetCell.value = null
}

// A portrait screen leaves room at its sides, which its other pages take.
const PAGE_GAP = 20
/** The room the canvas keeps around a device for its frame. */
const FRAME_ROOM = 24
/** The view and zoom row above a free-form page. */
const VIEW_ROW = 44
const room = ref<HTMLElement>()
const roomSize = ref({ w: 0, h: 0 })
let observer: ResizeObserver | undefined
onMounted(() => {
  observer = new ResizeObserver(
    ([entry]) => (roomSize.value = { w: entry.contentRect.width, h: entry.contentRect.height }),
  )
  observer.observe(room.value!)
})
onBeforeUnmount(() => observer?.disconnect())

const pageIndex = computed(() => screen.value.pages.indexOf(page.value))
const pageHeight = computed(() => roomSize.value.h - FRAME_ROOM - (free.value ? VIEW_ROW : 0))
const pageWidth = computed(() => (pageHeight.value * device.value.w) / device.value.h)
/** The other pages drawn beside the open one, with their place among the pages. */
const besidePages = computed(() => {
  if (device.value.h <= device.value.w || view.value !== 'design') return []
  const space = { w: roomSize.value.w - FRAME_ROOM, h: pageHeight.value }
  const fits = pagesThatFit(space, device.value, PAGE_GAP)
  return pageWindow(screen.value.pages.length, pageIndex.value, fits)
    .filter(index => index !== pageIndex.value)
    .map(index => ({ index, page: screen.value.pages[index] }))
})
const shownTheme = computed(() =>
  previewDark.value ? screen.value.settings.darkTheme : screen.value.settings.theme,
)

defineExpose({
  openPageId: computed(() => page.value.id),
  showPage: (id: string) => (pageId.value = id),
  addPage,
  carryOver,
})
</script>

<template>
  <section class="workspace" aria-label="Open screen">
    <StageToolbar
      :screen="screen"
      :can-undo="canUndo"
      :can-redo="canRedo"
      :preview-dark="previewDark"
      :same-theme="sameTheme"
      :online="online"
      :preview-on="previewOn"
      :dirty="dirty"
      :bigger="bigger"
      @undo="undo"
      @redo="redo"
      @update:preview-dark="previewDark = $event"
      @choose-dark-theme="chooseDarkTheme"
      @update:preview-on="previewOn = $event"
      @update:bigger="emit('update:bigger', $event)"
      @preview="preview"
      @save="save"
      @show-tablets="emit('showTablets')"
    />
    <MovedNote v-if="!free" class="moved" :moved="moved.ids.size" :dropped="moved.dropped" />
    <div class="work">
      <aside v-if="free && !bigger" class="layers" aria-label="Layers">
        <header>
          <h2>Layers</h2>
          <button class="icon" title="Add to the page" @click="emit('update:tab', 'add')">
            <MdiIcon name="plus" :size="18" />
          </button>
        </header>
        <ComponentTree />
      </aside>
      <div ref="room" class="room">
        <EditorCanvasSection
          class="open-page"
          :class="{ beside: besidePages.length }"
          :style="{
            order: pageIndex,
            '--page-width': `${pageWidth + FRAME_ROOM}px`,
          }"
          :screen="screen"
          :page="page"
          :free="free"
          :device="device"
          :view="view"
          :selected-id="selectedId"
          :moved-ids="moved.ids"
          :moved-dropped="moved.dropped"
          :show-note="false"
          :show-moved="false"
          centered
          @update:view="view = $event"
          @update:selected-id="selectOnly"
          @move="moveTile"
          @add="add"
          @pick-cell="pickCell"
        />
        <div
          v-for="entry in besidePages"
          :key="entry.page.id"
          class="beside-page"
          :style="{ order: entry.index, width: `${pageWidth}px`, height: `${pageHeight}px` }"
        >
          <ScreenPreview
            :screen="screen"
            :page-id="entry.page.id"
            :device="device"
            :theme-id="shownTheme"
          />
          <button
            class="cover"
            :aria-label="`Open ${entry.page.title}`"
            :title="`Open ${entry.page.title}`"
            @click="pageId = entry.page.id"
          />
        </div>
        <ResizeGrips
          v-if="active && free && view !== 'code' && node && node.id !== page.root?.id"
          :key="node.id"
          :node="node"
          :device="device"
        />
      </div>
    </div>

    <Teleport defer :to="panel">
      <div v-show="tab === 'add'" class="fields">
        <ComponentPalette v-if="free" :screen="screen" :page="page" />
        <template v-else>
          <p v-if="targetCell" class="target" role="status">
            <span class="grow">
              The next tile goes in column {{ targetCell.col + 1 }}, row {{ targetCell.row + 1 }}.
            </span>
            <button class="icon" title="Use the first free spot" @click="targetCell = null">
              <MdiIcon name="close" :size="16" />
            </button>
          </p>
          <EntityLibrary :screen="screen" :page="page" @add="addFromLibrary" />
        </template>
      </div>
      <div v-if="tab === 'selected'" class="fields">
        <ShowItAs v-if="node" :node="node" />
        <SelectionFields
          v-if="hasSelection"
          :node="node"
          :tile="selected"
          :tiles="groupTiles"
          :page="page"
          :screen="screen"
          @close="clearSelection"
          @remove="removeTile"
        />
        <p v-else class="muted note">Click something on the tablet to change it.</p>
      </div>
      <div v-if="tab === 'page'" class="fields">
        <div v-if="!free" class="setting">
          <span class="muted">Columns × rows, on every grid page</span>
          <GridSizeStepper :grid="screen.grid" @resize="resize" />
        </div>
        <PagePanel
          :screen="screen"
          :page="page"
          @delete="deletePage"
          @convert="convert"
          @duplicate="duplicatePage"
          @add-page="addPage"
        />
      </div>
      <div v-if="tab === 'screen'" class="fields">
        <div class="setting">
          <span class="muted">Shown at the size of</span>
          <DeviceSizePicker
            :device-key="deviceKey"
            :devices="devices"
            :custom-dpi="customDpi"
            :device="device"
            :shown-size="shownSize"
            @pick-device="pickDevice"
            @update:custom-dpi="customDpi = $event"
            @set-custom="setCustom"
            @rotate-custom="rotateCustom"
          />
        </div>
        <ScreenPanel :screen="screen" :device-width="device.w" />
        <div class="setting screen-file">
          <p v-if="dirty" class="muted note">
            Duplicate and Export use the last saved version of this screen.
          </p>
          <div class="row wrap">
            <button @click="emit('duplicate')">Duplicate</button>
            <button @click="emit('export')">Export</button>
            <button class="danger" @click="emit('remove')">Delete screen</button>
          </div>
        </div>
      </div>
    </Teleport>
  </section>
</template>

<style scoped>
.workspace {
  flex: 1;
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 10px 16px 8px;
}

.moved {
  color: #ffe18c;
}

.work {
  flex: 1;
  min-height: 0;
  display: flex;
  gap: 14px;
}

.layers {
  flex: 0 0 210px;
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 8px;
  border-radius: 10px;
  background: var(--card);
}

.layers header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-left: 4px;
}

.layers h2 {
  font-size: 15px;
}

.layers :deep(.tree) {
  flex: 1;
}

/* The panel has its own heading. */
.layers :deep(.tree > h3) {
  display: none;
}

.room {
  position: relative;
  flex: 1;
  min-width: 0;
  min-height: 0;
  display: flex;
  justify-content: center;
  align-items: flex-end;
  gap: 8px;
}

.open-page {
  align-self: stretch;
}

.open-page.beside {
  flex: 0 0 var(--page-width);
}

.open-page.beside :deep(.toolbar) {
  gap: 4px;
}

.open-page.beside :deep(.views-toggle button) {
  padding: 5px 8px;
}

.beside-page {
  position: relative;
  flex: none;
  margin-bottom: 14px;
  opacity: 0.75;
}

.beside-page:hover {
  opacity: 1;
}

.beside-page :deep(.screen-preview) {
  height: 100%;
}

.cover {
  position: absolute;
  inset: 0;
  width: 100%;
  border-color: transparent;
  background: transparent;
}

.fields {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.note {
  margin: 0;
}

.target {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 0;
  padding: 6px 6px 6px 12px;
  border-radius: 8px;
  background: #203853;
}

.setting {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 8px;
  padding-bottom: 14px;
  border-bottom: 1px solid var(--line);
}

.setting :deep(select) {
  max-width: 250px;
}

.setting :deep(.custom-size) {
  flex-wrap: wrap;
}

.screen-file {
  padding: 14px 0 0;
  border-top: 1px solid var(--line);
  border-bottom: 0;
}

.wrap {
  flex-wrap: wrap;
}

@media (max-width: 900px) {
  .work {
    flex-direction: column;
  }

  .layers {
    flex: none;
    max-height: 200px;
  }

  .room {
    flex: none;
    height: 60vh;
  }
}
</style>
