<script setup lang="ts">
// "Add a starter page": a list of the ready-made pages, beside the buttons that add an empty one.
import { STARTER_PAGES, type StarterKind } from '../model/starterPages'

const emit = defineEmits<{ pick: [kind: StarterKind] }>()

/** Adds the chosen page and goes back to the prompt, so the same page can be chosen again. */
function choose(event: Event): void {
  const list = event.target as HTMLSelectElement
  const kind = list.value as StarterKind
  list.value = ''
  if (kind) emit('pick', kind)
}
</script>

<template>
  <select
    class="starter"
    title="Add a ready-made page to link your own entities to"
    aria-label="Add a starter page"
    @change="choose"
  >
    <option value="">Add a starter page…</option>
    <option v-for="starter in STARTER_PAGES" :key="starter.kind" :value="starter.kind">
      {{ starter.title }}
    </option>
  </select>
</template>

<style scoped>
.starter {
  width: auto;
  max-width: 100%;
  color: var(--ink);
  font-size: 12px;
}
</style>
