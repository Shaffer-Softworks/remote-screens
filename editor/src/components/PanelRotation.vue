<script setup lang="ts">
// How the ESP32 panels that show a screen are turned. That is a setting of each panel, so a button opens it there.
import { computed, onMounted, ref } from 'vue'
import { api } from '../api'
import { rotationName, type Esp32PanelStatus } from '../model/esp32Panel'
import { playersOf, state } from '../store'
import Esp32PanelsDialog from './Esp32PanelsDialog.vue'

const props = defineProps<{ screenId: string }>()
const players = computed(() =>
  state.info?.esp32Panels ? playersOf(props.screenId).filter(player => player.panel) : [],
)
const panels = ref<Esp32PanelStatus[]>([])
const isOpen = ref(false)

onMounted(load)

async function load(): Promise<void> {
  if (!players.value.length) return
  panels.value = await api.esp32Panels().catch(() => panels.value)
}

function rotationOf(deviceId: string): string {
  const panel = panels.value.find(entry => entry.deviceId === deviceId)
  return panel ? rotationName(panel.rotation ?? 0, panel) : ''
}

async function close(): Promise<void> {
  isOpen.value = false
  await load()
}
</script>

<template>
  <div v-for="player in players" :key="player.deviceId" class="rotation">
    <span class="grow">Orientation of {{ player.name }}<strong>{{ rotationOf(player.deviceId) }}</strong></span>
    <button aria-haspopup="dialog" :aria-label="`Rotate ${player.name}`" @click="isOpen = true">Rotate</button>
  </div>
  <Esp32PanelsDialog v-if="isOpen" @close="close" />
</template>

<style scoped>
.rotation {
  display: flex;
  align-items: center;
  gap: 10px;
}

.rotation strong {
  display: block;
}
</style>
