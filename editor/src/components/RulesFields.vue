<script setup lang="ts">
import { computed } from 'vue'
import { BACKGROUND_SWATCHES, INK_SWATCHES, PASTEL_KEYS } from '../model/palette'
import {
  COLOR_TARGETS,
  newColorRule,
  newComponentColorRule,
  newCondition,
  newTextRule,
} from '../model/rules'
import type { ColorRule, ColorTarget, Condition, TextRule } from '../model/types'
import ColorSwatches from './ColorSwatches.vue'
import ConditionRow from './ConditionRow.vue'

// Show when (every condition must hold) and Colour when (the first rule that holds wins). A tile's colour rules
// light the tile; a free-form component's each paint one part of it (`parts`).
const props = defineProps<{
  target: { showWhen?: Condition[]; colorWhen?: ColorRule[]; textWhen?: TextRule[] }
  ownEntityId?: string
  /** Offer Colour when too. */
  colors?: boolean
  /** Each colour rule picks the part it paints: background, text or icon colour, or border. */
  parts?: boolean
  /** Offer Text when: other words while a condition holds (text components). */
  texts?: boolean
  /** What the note calls the thing being hidden. */
  noun?: string
}>()

const colorNote = computed(() =>
  props.parts
    ? `For each part, the first rule that holds paints it. Otherwise the ${props.noun ?? 'component'} keeps its own colour.`
    : 'The first rule that holds lights the tile in its colour.',
)

/** The swatches a rule offers: surfaces for a fill, inks for words and outlines, pastels for a tile. */
function swatchesFor(rule: ColorRule): string[] {
  if (!props.parts) return [...PASTEL_KEYS]
  return (rule.target ?? 'background') === 'background' ? BACKGROUND_SWATCHES : INK_SWATCHES
}

function setPart(rule: ColorRule, part: ColorTarget): void {
  rule.target = part
}

function addCondition(): void {
  ;(props.target.showWhen ??= []).push(newCondition())
}

function removeCondition(index: number): void {
  props.target.showWhen?.splice(index, 1)
  if (!props.target.showWhen?.length) delete props.target.showWhen
}

function addColorRule(): void {
  ;(props.target.colorWhen ??= []).push(props.parts ? newComponentColorRule() : newColorRule())
}

function removeColorRule(index: number): void {
  props.target.colorWhen?.splice(index, 1)
  if (!props.target.colorWhen?.length) delete props.target.colorWhen
}

function addTextRule(): void {
  ;(props.target.textWhen ??= []).push(newTextRule())
}

function removeTextRule(index: number): void {
  props.target.textWhen?.splice(index, 1)
  if (!props.target.textWhen?.length) delete props.target.textWhen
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
    <p class="muted note">{{ colorNote }}</p>
    <div v-for="(rule, index) in target.colorWhen ?? []" :key="index" class="rule">
      <ConditionRow
        :condition="rule.condition"
        :own-entity-id="ownEntityId"
        @remove="removeColorRule(index)"
      />
      <label v-if="parts" class="part">
        Paints
        <select
          :value="rule.target ?? 'background'"
          @change="setPart(rule, ($event.target as HTMLSelectElement).value as ColorTarget)"
        >
          <option v-for="entry in COLOR_TARGETS" :key="entry.target" :value="entry.target">
            {{ entry.label }}
          </option>
        </select>
      </label>
      <ColorSwatches
        :model-value="rule.color"
        :keys="swatchesFor(rule)"
        :clearable="false"
        @update:model-value="color => color && (rule.color = color)"
      />
    </div>
    <button type="button" class="add" @click="addColorRule">Add colour rule</button>
  </div>

  <div v-if="texts" class="field">
    <span class="label">Text when</span>
    <p class="muted note">
      The first rule that holds says its words. Otherwise the {{ noun ?? 'component' }} shows its
      usual text.
    </p>
    <div v-for="(rule, index) in target.textWhen ?? []" :key="index" class="rule">
      <ConditionRow
        :condition="rule.condition"
        :own-entity-id="ownEntityId"
        @remove="removeTextRule(index)"
      />
      <input v-model="rule.text" placeholder="Text while this holds" aria-label="Text" />
    </div>
    <button type="button" class="add" @click="addTextRule">Add text rule</button>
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

.part {
  display: flex;
  align-items: center;
  gap: 6px;
}

.add {
  align-self: flex-start;
  color: var(--ink);
}
</style>
