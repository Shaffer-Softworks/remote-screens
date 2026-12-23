<script setup lang="ts">
import { chooseDashboardLayout, dashboardLayout, type DashboardLayout } from '../model/dashboardLayout'

const props = defineProps<{ beforeChange?: () => boolean }>()

function choose(layout: DashboardLayout): void {
  if (layout === dashboardLayout.value) return
  if (props.beforeChange && !props.beforeChange()) return
  chooseDashboardLayout(layout)
}
</script>

<template>
  <div class="layout-switch" role="group" aria-label="Dashboard layout">
    <button type="button" :aria-pressed="dashboardLayout === 'current'" @click="choose('current')">Current</button>
    <button type="button" :aria-pressed="dashboardLayout === 'new'" @click="choose('new')">New</button>
    <button type="button" :aria-pressed="dashboardLayout === 'stage'" @click="choose('stage')">Stage</button>
  </div>
</template>
