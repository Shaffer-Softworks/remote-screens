<script setup lang="ts">
import { PASTEL_KEYS } from '../model/palette'
import { newColorRule, newCondition } from '../model/rules'
import type { ColorRule, Condition } from '../model/types'
import ColorSwatches from './ColorSwatches.vue'
import ConditionRow from './ConditionRow.vue'

// Show when (every condition must hold) and, for a tile, Colour when (the first rule that holds wins).
const props = defineProps<{
  target: { showWhen?: Condition[]; colorWhen?: ColorRule[] }
  ownEntityId?: string
  /** Offer Colour when too; free-form components only take Show when. */
  colors?: boolean
  /** What the note calls the thing being hidden. */
  noun?: string
}>()

function addCondition(): void {
  ;(props.target.showWhen ??= []).push(newCondition())
}

function removeCondition(index: number): void {
  props.target.showWhen?.splice(index, 1)
  if (!props.target.showWhen?.length) delete props.target.showWhen
}

function addColorRule(): void {
  ;(props.target.colorWhen ??= []).push(newColorRule())
}

function removeColorRule(index: number): void {
  props.target.colorWhen?.splice(index, 1)
  if (!props.target.colorWhen?.length) delete props.target.colorWhen
}
</script>

<template>
  <div class="field">
    <span class="label">Show when</span>
    <p class="muted note">
      {{
        target.showWhen?.length
          ? `The ${noun ?? 'tile'} shows only while all of these hold.`
          : `Always shown. Add a condition to show the ${noun ?? 'tile'} only sometimes.`
      }}
    </p>
    <ConditionRow
      v-for="(condition, index) in target.showWhen ?? []"
      :key="index"
      :condition="condition"
      :own-entity-id="ownEntityId"
      @remove="removeCondition(index)"
    />
    <button type="button" class="add" @click="addCondition">Add condition</button>
  </div>

  <div v-if="colors" class="field">
    <span class="label">Colour when</span>
    <p class="muted note">The first rule that holds lights the tile in its colour.</p>
    <div v-for="(rule, index) in target.colorWhen ?? []" :key="index" class="rule">
      <ConditionRow
        :condition="rule.condition"
        :own-entity-id="ownEntityId"
        @remove="removeColorRule(index)"
      />
      <ColorSwatches
        :model-value="rule.color"
        :keys="[...PASTEL_KEYS]"
        :clearable="false"
        @update:model-value="color => color && (rule.color = color)"
      />
    </div>
    <button type="button" class="add" @click="addColorRule">Add colour rule</button>
  </div>
</template>

<style scoped>
.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 12px;
  color: var(--muted);
}

.label {
  font-size: 12px;
}

.note {
  margin: 0;
}

.rule {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.add {
  align-self: flex-start;
  color: var(--ink);
}
</style>
