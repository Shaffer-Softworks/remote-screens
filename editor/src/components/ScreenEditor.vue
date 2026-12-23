<script setup lang="ts">
import { ref } from 'vue'
import { chooseDashboardLayout } from '../model/dashboardLayout'
import EditorToolbar from './EditorToolbar.vue'
import EditorLayoutCanvas from './layouts/EditorLayoutCanvas.vue'
import { useScreenEditor } from './useScreenEditor'

const emit = defineEmits<{ close: [] }>()

const railTool = ref<'insert' | 'layers' | 'page' | 'screen' | null>(null)
const {
  screen,
  page,
  pageId,
  free,
  selectedId,
  selected,
  selectOnly,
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
} = useScreenEditor({ onShowSettings: panel => (railTool.value = panel) })

/** The open screen stays open in Stage, with its unsaved edits and undo history. */
function tryStage(): void {
  carryOver()
  chooseDashboardLayout('stage')
}
</script>

<template>
  <div class="editor">
    <EditorToolbar
      :screen="screen"
      :can-undo="canUndo"
      :can-redo="canRedo"
      :preview-dark="previewDark"
      :same-theme="sameTheme"
      :free="free"
      :device-key="deviceKey"
      :devices="devices"
      :custom-dpi="customDpi"
      :device="device"
      :shown-size="shownSize"
      :online="online"
      :preview-on="previewOn"
      :dirty="dirty"
      @close="emit('close')"
      @undo="undo"
      @redo="redo"
      @update:preview-dark="previewDark = $event"
      @choose-dark-theme="chooseDarkTheme"
      @pick-device="pickDevice"
      @update:custom-dpi="customDpi = $event"
      @set-custom="setCustom"
      @rotate-custom="rotateCustom"
      @resize="resize"
      @update:preview-on="previewOn = $event"
      @preview="preview"
      @save="save"
      @try-stage="tryStage"
    />

    <EditorLayoutCanvas
      :screen="screen"
      :page="page"
      :free="free"
      :device="device"
      :view="view"
      :selected-id="selectedId"
      :selected="selected"
      :node="node"
      :rail-tool="railTool"
      :moved-ids="moved.ids"
      :moved-dropped="moved.dropped"
      @update:view="view = $event"
      @update:selected-id="selectOnly"
      @update:page-id="pageId = $event"
      @update:rail-tool="railTool = $event"
      @move="moveTile"
      @add="add"
      @delete-page="deletePage"
      @duplicate-page="duplicatePage"
      @convert="convert"
      @remove-tile="removeTile"
      @add-page="addPage"
    />
  </div>
</template>

<style scoped>
.editor {
  display: flex;
  flex-direction: column;
  height: 100vh;
}
</style>
