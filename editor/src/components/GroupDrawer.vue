<script setup lang="ts">
import { computed } from 'vue'
import { moveTargets, moveTileToPage } from '../model/pages'
import { PASTEL_KEYS } from '../model/palette'
import type { Page, Screen, Tile } from '../model/types'
import { toast } from '../store'
import ColorSwatches from './ColorSwatches.vue'

// What several selected grid tiles can do together: take one colour, go to another page, or go.
const props = defineProps<{ tiles: Tile[]; page: Page; screen: Screen }>()
const emit = defineEmits<{ close: [] }>()

/** The colour they share, or undefined when they differ or keep their default. */
const color = computed({
  get: () => {
    const colors = new Set(props.tiles.map(tile => tile.color))
    return colors.size === 1 ? props.tiles[0].color : undefined
  },
  set: (value: string | undefined) => {
    for (const tile of props.tiles) tile.color = value
  },
})

const targets = computed(() => moveTargets(props.screen, props.page))

function moveToPage(event: Event): void {
  const select = event.target as HTMLSelectElement
  const target = targets.value.find(page => page.id === select.value)
  select.value = ''
  if (!target) return
  const tiles = [...props.tiles]
  const moved = tiles.filter(tile =>
    moveTileToPage(tile, props.page, target, props.screen.grid),
  ).length
  if (moved < tiles.length) {
    toast(`Moved ${moved} of ${tiles.length} tiles to ${target.title}; the rest had no room`)
  } else {
    toast(`Moved ${moved} tiles to ${target.title}`)
  }
  emit('close')
}

function removeAll(): void {
  const ids = new Set(props.tiles.map(tile => tile.id))
  props.page.tiles = props.page.tiles.filter(tile => !ids.has(tile.id))
  emit('close')
}
</script>

<template>
  <div class="drawer">
    <p class="muted note">
      Shift-click adds or removes a tile. Arrow keys move them together; Ctrl or ⌘ with C, X and V
      copies, cuts and pastes them, on this page or another screen.
    </p>
    <div class="field">
      <span class="label">Colour</span>
      <ColorSwatches v-model="color" :keys="[...PASTEL_KEYS]" />
    </div>
    <div class="row actions">
      <select
        v-if="targets.length"
        aria-label="Move to page"
        title="Move these tiles to another grid page"
        @change="moveToPage"
      >
        <option value="">Move to page…</option>
        <option v-for="target in targets" :key="target.id" :value="target.id">
          {{ target.title }}
        </option>
      </select>
      <span class="grow" />
      <button class="danger" @click="removeAll">Remove {{ tiles.length }}</button>
    </div>
  </div>
</template>

<style scoped>
.drawer {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.note {
  margin: 0;
  font-size: 12px;
}

.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 12px;
  color: var(--muted);
}

.actions {
  padding-top: 6px;
  border-top: 1px solid var(--line);
}

.actions > select {
  min-width: 0;
  max-width: 170px;
}
</style>
