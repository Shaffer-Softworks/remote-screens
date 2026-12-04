<script setup lang="ts">
import { computed, useId } from 'vue'
import { OPS, describe, isNumeric, needsValue, problemOf } from '../model/rules'
import type { Condition, ConditionOp } from '../model/types'
import { state } from '../store'
import MdiIcon from './MdiIcon.vue'

// One condition of a Show when or Colour when rule: an entity (blank for the tile's own), an optional attribute,
// how to compare, and the value to compare with.
const props = defineProps<{ condition: Condition; ownEntityId?: string }>()
const emit = defineEmits<{ remove: [] }>()

const listId = useId()
const problem = computed(() => problemOf(props.condition, !!props.ownEntityId))

function setOp(op: ConditionOp): void {
  props.condition.op = op
  if (!needsValue(op)) delete props.condition.value
}
</script>

<template>
  <div class="condition" :title="describe(condition, ownEntityId)">
    <div class="row">
      <input
        v-model.trim="condition.entityId"
        class="grow"
        :list="listId"
        :placeholder="ownEntityId ? `This tile (${ownEntityId})` : 'Entity'"
        aria-label="Entity"
      />
      <datalist :id="listId">
        <option v-for="entity in state.entities" :key="entity.entityId" :value="entity.entityId">
          {{ entity.name }}
        </option>
      </datalist>
      <button type="button" class="icon" title="Remove the condition" @click="emit('remove')">
        <MdiIcon name="close" :size="16" />
      </button>
    </div>
    <div class="row">
      <input
        v-model.trim="condition.attribute"
        class="attribute"
        placeholder="State"
        title="An attribute to test instead of the state, such as hvac_action"
        aria-label="Attribute"
      />
      <select
        :value="condition.op"
        aria-label="Compare"
        @change="setOp(($event.target as HTMLSelectElement).value as ConditionOp)"
      >
        <option v-for="entry in OPS" :key="entry.op" :value="entry.op">{{ entry.label }}</option>
      </select>
      <input
        v-if="needsValue(condition.op)"
        v-model.trim="condition.value"
        class="grow"
        :inputmode="isNumeric(condition.op) ? 'decimal' : 'text'"
        :placeholder="isNumeric(condition.op) ? '30' : 'home'"
        aria-label="Value"
      />
    </div>
    <span v-if="problem" class="error">{{ problem }}</span>
  </div>
</template>

<style scoped>
.condition {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 6px 0;
  border-bottom: 1px dashed var(--line);
}

.row {
  display: flex;
  gap: 6px;
  align-items: center;
}

.row > :is(input, select) {
  min-width: 0;
  color: var(--ink);
  font-size: 13px;
}

.attribute {
  width: 110px;
}

.error {
  color: var(--danger);
  font-size: 12px;
}
</style>
