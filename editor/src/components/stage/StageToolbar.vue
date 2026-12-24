<script setup lang="ts">
// What you do to the open screen, above it: its name, undo, how the preview looks, and save.
import { computed } from 'vue'
import { PREVIEW_STATES } from '../../model/previewStates'
import type { Screen } from '../../model/types'
import { playersOf, previewStates } from '../../store'
import MdiIcon from '../MdiIcon.vue'

const props = defineProps<{
  screen: Screen
  canUndo: boolean
  canRedo: boolean
  previewDark: boolean
  sameTheme: boolean
  online: { deviceId: string; name: string }[]
  previewOn: string
  dirty: boolean
  bigger: boolean
}>()

const emit = defineEmits<{
  undo: []
  redo: []
  'update:previewDark': [value: boolean]
  chooseDarkTheme: []
  'update:previewOn': [value: string]
  'update:bigger': [value: boolean]
  preview: []
  save: []
  showTablets: []
}>()

/** Which tablets show this screen, in words. */
const shownOn = computed(() => {
  const names = playersOf(props.screen.id).map(player => player.name)
  if (!names.length) return 'Not on a tablet yet'
  return names.length > 2 ? `Shown on ${names.length} tablets` : `Shown on ${names.join(' and ')}`
})
</script>

<template>
  <div class="stage-toolbar">
    <div class="title">
      <input v-model="screen.name" class="name" aria-label="Screen name" title="Screen name" />
      <button
        class="shown-on"
        :title="`${shownOn}. Open the tablets.`"
        @click="emit('showTablets')"
      >
        {{ shownOn }}
      </button>
    </div>
    <button class="icon" title="Undo (Ctrl+Z)" :disabled="!canUndo" @click="emit('undo')">
      <MdiIcon name="undo" :size="18" />
    </button>
    <button class="icon" title="Redo (Ctrl+Shift+Z)" :disabled="!canRedo" @click="emit('redo')">
      <MdiIcon name="redo" :size="18" />
    </button>
    <span class="grow" />
    <div class="segments" role="group" aria-label="Theme shown">
      <button :aria-pressed="!previewDark" @click="emit('update:previewDark', false)">Day</button>
      <button :aria-pressed="previewDark" @click="emit('update:previewDark', true)">Dark</button>
    </div>
    <button
      v-if="sameTheme"
      class="icon"
      title="Day and dark use the same theme, so they look alike. Choose a dark theme in the Screen tab."
      @click="emit('chooseDarkTheme')"
    >
      <MdiIcon name="information-outline" :size="18" />
    </button>
    <select
      v-model="previewStates"
      aria-label="Preview states"
      title="Show every entity as it is, or all on, off or unavailable"
    >
      <option v-for="option in PREVIEW_STATES" :key="option.value" :value="option.value">
        {{ option.label }}
      </option>
    </select>
    <button
      class="icon"
      :aria-pressed="bigger"
      :title="bigger ? 'Show the panels again' : 'Make the preview bigger'"
      @click="emit('update:bigger', !bigger)"
    >
      <MdiIcon :name="bigger ? 'arrow-collapse' : 'arrow-expand'" :size="18" />
    </button>
    <select
      v-if="online.length > 1"
      class="preview-on"
      :value="previewOn"
      aria-label="Preview on"
      @change="emit('update:previewOn', ($event.target as HTMLSelectElement).value)"
    >
      <option value="">First tablet</option>
      <option v-for="player in online" :key="player.deviceId" :value="player.deviceId">
        {{ player.name }}
      </option>
    </select>
    <button
      :disabled="online.length === 0"
      title="Show this version on a tablet without saving"
      @click="emit('preview')"
    >
      Preview
    </button>
    <button class="primary" :disabled="!dirty" @click="emit('save')">Save</button>
  </div>
</template>

<style scoped>
.stage-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  flex: none;
}

.title {
  flex: 0 1 230px;
  min-width: 0;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
}

.shown-on {
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--muted);
  font-size: 12px;
}

.shown-on:hover {
  color: #9acaff;
}

.name {
  width: 100%;
  margin-left: -8px;
  padding: 1px 8px;
  border-color: transparent;
  background: transparent;
  font-size: 20px;
  font-weight: 500;
}

.name:hover {
  border-color: var(--line);
}

.preview-on {
  max-width: 140px;
}

.icon {
  border-color: transparent;
  background: transparent;
}
</style>
