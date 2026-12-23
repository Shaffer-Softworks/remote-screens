<script setup lang="ts">
// Turns the selected component into another control for the same entity, such as a tile into a slider.
import { computed } from 'vue'
import { SHOWN_AS, showAs, shownEntityId, waysToShow } from '../../model/showAs'
import type { Node } from '../../model/types'
import { entityById } from '../../store'
import MdiIcon from '../MdiIcon.vue'

const props = defineProps<{ node: Node }>()

const selectedNode = computed(() => props.node)
const entity = computed(() => entityById.value.get(shownEntityId(selectedNode.value) ?? ''))
const ways = computed(() => {
  const types = waysToShow(selectedNode.value, entity.value)
  return SHOWN_AS.filter(way => types.includes(way.type))
})
</script>

<template>
  <div v-if="ways.length > 1" class="show-as" role="group" aria-label="Show it as">
    <span class="muted">Show it as</span>
    <div class="ways">
      <button
        v-for="way in ways"
        :key="way.type"
        :aria-pressed="way.type === node.type"
        @click="showAs(selectedNode, way.type, entity)"
      >
        <MdiIcon :name="way.icon" :size="20" />
        {{ way.label }}
      </button>
    </div>
  </div>
</template>

<style scoped>
.show-as {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding-bottom: 14px;
  border-bottom: 1px solid var(--line);
}

.ways {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(54px, 1fr));
  gap: 6px;
}

.ways button {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  padding: 8px 2px;
  font-size: 12px;
}

.ways button[aria-pressed='true'] {
  background: #203853;
  color: #9acaff;
  border-color: #4b9bff;
}
</style>
