<script setup lang="ts">
import { computed } from 'vue'
import type { HomeAt, PageRules, Screen } from '../model/types'
import MdiIcon from './MdiIcon.vue'

// The page the tablet opens on waking, and its home page by time of day. The tablet runs both itself.
const props = defineProps<{ screen: Screen }>()

const rules = computed<PageRules>(() => props.screen.pageRules ?? {})

// Writes go to the screen's own rules, made on the first change.
function ownRules(): PageRules {
  return (props.screen.pageRules ??= {})
}
const schedule = computed<HomeAt[]>(() => rules.value.homeSchedule ?? [])

function setWakePage(pageId: string): void {
  if (pageId) ownRules().wakePage = pageId
  else delete ownRules().wakePage
}

function addHome(): void {
  const used = new Set(schedule.value.map(entry => entry.at))
  const at = ['07:00', '12:00', '18:00', '21:00'].find(time => !used.has(time)) ?? '00:00'
  ;(ownRules().homeSchedule ??= []).push({ at, page: props.screen.homePage })
}

function removeHome(index: number): void {
  rules.value.homeSchedule?.splice(index, 1)
  if (!rules.value.homeSchedule?.length) delete rules.value.homeSchedule
}
</script>

<template>
  <label class="field">
    On waking, open
    <select
      :value="rules.wakePage ?? ''"
      @change="setWakePage(($event.target as HTMLSelectElement).value)"
    >
      <option value="">The page it was on</option>
      <option v-for="page in screen.pages" :key="page.id" :value="page.id">{{ page.title }}</option>
    </select>
  </label>
  <div class="field">
    <span>Home page by time of day</span>
    <p class="muted note">
      {{
        schedule.length
          ? 'Each page is home from its time until the next, overnight too. Back and Back to the home page go there, and a tablet asleep or still on the old home page switches by itself.'
          : 'The home page all day. Add times to change it, such as a kitchen page in the morning.'
      }}
    </p>
    <div v-for="(entry, index) in schedule" :key="index" class="row">
      <input v-model="entry.at" type="time" required aria-label="From" />
      <select v-model="entry.page" class="grow" aria-label="Home page">
        <option v-for="page in screen.pages" :key="page.id" :value="page.id">
          {{ page.title }}
        </option>
      </select>
      <button type="button" class="icon" title="Remove this time" @click="removeHome(index)">
        <MdiIcon name="close" :size="16" />
      </button>
    </div>
    <button type="button" class="add" @click="addHome">Add a time</button>
  </div>
</template>

<style scoped>
.row {
  display: flex;
  gap: 6px;
  align-items: center;
}

.row > :is(input, select) {
  min-width: 0;
  color: var(--ink);
}

.note {
  margin: 0;
}

.add {
  align-self: flex-start;
  color: var(--ink);
}
</style>
