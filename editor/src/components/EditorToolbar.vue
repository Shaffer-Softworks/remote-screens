<script setup lang="ts">
import type { DevicePreset } from '../model/devices'
import { PREVIEW_STATES } from '../model/previewStates'
import { previewStates } from '../store'
import type { Screen } from '../model/types'
import DeviceSizePicker from './DeviceSizePicker.vue'
import GridSizeStepper from './GridSizeStepper.vue'
import MdiIcon from './MdiIcon.vue'

defineProps<{
  screen: Screen
  canUndo: boolean
  canRedo: boolean
  previewDark: boolean
  sameTheme: boolean
  free: boolean
  deviceKey: string
  devices: DevicePreset[]
  customDpi: number
  device: DevicePreset
  shownSize: (dp: number) => number
  online: { deviceId: string; name: string }[]
  previewOn: string
  dirty: boolean
}>()

const emit = defineEmits<{
  close: []
  undo: []
  redo: []
  'update:previewDark': [value: boolean]
  chooseDarkTheme: []
  pickDevice: [key: string]
  'update:customDpi': [value: number]
  setCustom: [dim: 'widthDp' | 'heightDp', value: number]
  rotateCustom: []
  resize: [cols: number, rows: number]
  'update:previewOn': [value: string]
  preview: []
  save: []
  tryStage: []
}>()
</script>

<template>
  <header class="bar">
    <button class="icon" title="Back to screens" @click="emit('close')">
      <MdiIcon name="arrow-left" />
    </button>
    <input v-model="screen.name" class="name" aria-label="Screen name" />
    <span class="row">
      <button class="icon" title="Undo (Ctrl+Z)" :disabled="!canUndo" @click="emit('undo')">
        <MdiIcon name="undo" :size="18" />
      </button>
      <button class="icon" title="Redo (Ctrl+Shift+Z)" :disabled="!canRedo" @click="emit('redo')">
        <MdiIcon name="redo" :size="18" />
      </button>
    </span>
    <button
      type="button"
      class="try-stage"
      title="Open this screen in the Stage design. Unsaved edits come along."
      @click="emit('tryStage')"
    >
      Try the Stage design
    </button>
    <span class="grow" />
    <div class="segments" title="Preview the screen's day theme or its dark theme">
      <button :class="{ active: !previewDark }" @click="emit('update:previewDark', false)">
        <MdiIcon name="white-balance-sunny" :size="16" /> Day
      </button>
      <button :class="{ active: previewDark }" @click="emit('update:previewDark', true)">
        <MdiIcon name="weather-night" :size="16" /> Dark
      </button>
    </div>
    <label
      class="row muted"
      title="Show every entity on the canvas as it is, or all on, off or unavailable"
    >
      <MdiIcon name="eye-outline" :size="18" />
      <select v-model="previewStates" aria-label="Preview states">
        <option v-for="option in PREVIEW_STATES" :key="option.value" :value="option.value">
          {{ option.label }}
        </option>
      </select>
    </label>
    <button
      v-if="sameTheme"
      class="icon muted"
      title="Day and dark use the same theme, so they look alike. Choose a dark theme in the Screen settings."
      @click="emit('chooseDarkTheme')"
    >
      <MdiIcon name="information-outline" :size="18" />
    </button>
    <DeviceSizePicker
      :device-key="deviceKey"
      :devices="devices"
      :custom-dpi="customDpi"
      :device="device"
      :shown-size="shownSize"
      @pick-device="emit('pickDevice', $event)"
      @update:custom-dpi="emit('update:customDpi', $event)"
      @set-custom="(dim, value) => emit('setCustom', dim, value)"
      @rotate-custom="emit('rotateCustom')"
    />
    <GridSizeStepper
      v-if="!free"
      :grid="screen.grid"
      @resize="(cols, rows) => emit('resize', cols, rows)"
    />
    <span class="row">
      <select
        v-if="online.length > 1"
        :value="previewOn"
        aria-label="Preview on"
        @change="emit('update:previewOn', ($event.target as HTMLSelectElement).value)"
      >
        <option value="">First tablet</option>
        <option v-for="p in online" :key="p.deviceId" :value="p.deviceId">{{ p.name }}</option>
      </select>
      <button
        :disabled="online.length === 0"
        title="Show this version on a tablet without saving"
        @click="emit('preview')"
      >
        Preview
      </button>
      <button class="primary" :disabled="!dirty" @click="emit('save')">Save</button>
    </span>
  </header>
</template>

<style scoped>
.bar {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 16px;
  background: var(--card);
  border-bottom: 1px solid var(--line);
  flex-wrap: wrap;
}

.name {
  font-size: 18px;
  border-color: transparent;
  background: transparent;
  max-width: 260px;
}

.name:hover {
  border-color: var(--line);
}

.try-stage {
  white-space: nowrap;
}

.segments {
  display: flex;
  gap: 4px;
}

.segments button {
  flex: 1;
  padding: 6px 4px;
}

.segments button.active {
  background: var(--ink);
  color: var(--bg);
  border-color: var(--ink);
}
</style>
