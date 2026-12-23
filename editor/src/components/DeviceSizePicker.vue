<script setup lang="ts">
// The size the canvas draws the screen at: a tablet showing it, a preset, or a custom size.
import { DENSITIES, type DevicePreset } from '../model/devices'
import MdiIcon from './MdiIcon.vue'

defineProps<{
  deviceKey: string
  devices: DevicePreset[]
  customDpi: number
  device: DevicePreset
  shownSize: (dp: number) => number
}>()

const emit = defineEmits<{
  pickDevice: [key: string]
  'update:customDpi': [value: number]
  setCustom: [dim: 'widthDp' | 'heightDp', value: number]
  rotateCustom: []
}>()

const CUSTOM = 'custom'
</script>

<template>
  <label class="row muted">
    <MdiIcon name="tablet" :size="18" />
    <select
      :value="deviceKey"
      aria-label="Device"
      @change="emit('pickDevice', ($event.target as HTMLSelectElement).value)"
    >
      <option v-for="d in devices" :key="d.key" :value="d.key">
        {{ d.label }} ({{ d.w }} × {{ d.h }})
      </option>
    </select>
  </label>
  <span
    v-if="deviceKey === CUSTOM"
    class="row custom-size"
    title="Width × height, in dp or in pixels at a density"
  >
    <input
      type="number"
      aria-label="Width"
      step="10"
      :value="shownSize(device.w)"
      @change="emit('setCustom', 'widthDp', Number(($event.target as HTMLInputElement).value))"
    />
    ×
    <input
      type="number"
      aria-label="Height"
      step="10"
      :value="shownSize(device.h)"
      @change="emit('setCustom', 'heightDp', Number(($event.target as HTMLInputElement).value))"
    />
    <select
      :value="customDpi"
      aria-label="Units"
      @change="emit('update:customDpi', Number(($event.target as HTMLSelectElement).value))"
    >
      <option :value="0">dp</option>
      <option v-for="d in DENSITIES" :key="d" :value="d">px at {{ d }} dpi</option>
    </select>
    <button class="icon" title="Swap width and height" @click="emit('rotateCustom')">
      <MdiIcon name="phone-rotate-landscape" :size="18" />
    </button>
  </span>
</template>

<style scoped>
.custom-size input {
  width: 76px;
}
</style>
