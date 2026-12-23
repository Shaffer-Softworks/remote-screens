<script setup lang="ts">
import { MAX_CELLS, MIN_CELLS } from '../model/grid'
import type { GridSize } from '../model/types'

defineProps<{ grid: GridSize }>()
const emit = defineEmits<{ resize: [cols: number, rows: number] }>()
</script>

<template>
  <span class="row stepper" title="Columns × rows">
    <button
      class="icon"
      :disabled="grid.cols <= MIN_CELLS"
      @click="emit('resize', grid.cols - 1, grid.rows)"
    >
      −
    </button>
    {{ grid.cols }}
    <button
      class="icon"
      :disabled="grid.cols >= MAX_CELLS"
      @click="emit('resize', grid.cols + 1, grid.rows)"
    >
      +
    </button>
    ×
    <button
      class="icon"
      :disabled="grid.rows <= MIN_CELLS"
      @click="emit('resize', grid.cols, grid.rows - 1)"
    >
      −
    </button>
    {{ grid.rows }}
    <button
      class="icon"
      :disabled="grid.rows >= MAX_CELLS"
      @click="emit('resize', grid.cols, grid.rows + 1)"
    >
      +
    </button>
  </span>
</template>

<style scoped>
.stepper button {
  width: 26px;
  height: 26px;
  justify-content: center;
  align-items: center;
  padding: 0;
}
</style>
