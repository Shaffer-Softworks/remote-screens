<script setup lang="ts">
import MdiIcon from './MdiIcon.vue'

/** How many tiles of a page were moved or shrunk to fit its grid, and how many found no room. */
defineProps<{ moved: number; dropped: number }>()
</script>

<template>
  <p v-if="moved || dropped" class="warn">
    <MdiIcon name="alert-outline" :size="16" />
    <template v-if="dropped">{{ dropped }} tile(s) do not fit this grid and are not shown. </template>
    <template v-if="moved"
      >{{ moved }} tile(s) were moved or shrunk to fit; drag them to place them.</template
    >
  </p>
</template>

<style scoped>
.warn {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 0;
  color: #9a6b00;
}
</style>
