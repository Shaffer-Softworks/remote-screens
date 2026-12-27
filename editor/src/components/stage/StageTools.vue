<script setup lang="ts">
// What works on tablets in general rather than on one: a list of tools, and the chosen one beside it.
import { ref } from 'vue'
import { playerReleaseUrl } from '../../model/playerRelease'
import { state } from '../../store'
import AdbPanel from '../AdbPanel.vue'
import BootAnimationPanel from '../BootAnimationPanel.vue'
import IntercomDesk from '../IntercomDesk.vue'
import MdiIcon from '../MdiIcon.vue'
import type { useScreenDashboard } from '../useScreenDashboard'

type Tool = 'intercom' | 'notify' | 'adb' | 'boot' | 'app'
const TOOLS: { id: Tool; label: string; icon: string }[] = [
  { id: 'intercom', label: 'Intercom', icon: 'microphone-outline' },
  { id: 'notify', label: 'Send a notification', icon: 'bell-outline' },
  { id: 'adb', label: 'ADB', icon: 'console' },
  { id: 'boot', label: 'Boot animation', icon: 'image-outline' },
  { id: 'app', label: 'Player app', icon: 'download' },
]

const props = defineProps<{ dashboard: ReturnType<typeof useScreenDashboard> }>()

// The dashboard is made once by StageView and never replaced.
const { adoptedTablets, intercomOpen, notificationTargets } = props.dashboard

const chosen = ref<Tool>('intercom')
/** The tools seen so far. They stay while another is on show, so that nothing typed or running is lost. */
const opened = ref(new Set<Tool>())

function choose(tool: Tool): void {
  chosen.value = tool
  opened.value.add(tool)
}
</script>

<template>
  <main class="tools-page" aria-label="Tools">
    <nav class="tools" aria-label="Tools">
      <button
        v-for="tool in TOOLS"
        :key="tool.id"
        :aria-current="chosen === tool.id ? 'true' : undefined"
        @click="choose(tool.id)"
      >
        <MdiIcon :name="tool.icon" :size="20" />
        <span>{{ tool.label }}</span>
        <small v-if="tool.id === 'intercom' && intercomOpen" class="running">Open</small>
      </button>
    </nav>
    <div class="tool">
      <section v-show="chosen === 'intercom'">
        <h1>Intercom</h1>
        <p class="muted">Talk to a tablet from this browser. It stays open while you use other pages.</p>
        <button :class="{ primary: !intercomOpen }" @click="intercomOpen = !intercomOpen">
          {{ intercomOpen ? 'Close intercom' : 'Open intercom' }}
        </button>
        <IntercomDesk v-if="intercomOpen" class="wide" />
      </section>
      <section v-if="chosen === 'notify'">
        <h1>Send a notification</h1>
        <p class="muted">
          {{
            adoptedTablets.length
              ? 'Send a message to one or more tablets.'
              : 'Pair a tablet first, then you can send it a message.'
          }}
        </p>
        <button class="primary" :disabled="!adoptedTablets.length" @click="notificationTargets = []">
          Write a notification
        </button>
      </section>
      <AdbPanel v-if="opened.has('adb')" v-show="chosen === 'adb'" />
      <BootAnimationPanel v-if="opened.has('boot')" v-show="chosen === 'boot'" />
      <section v-if="chosen === 'app'">
        <h1>Player app</h1>
        <p class="muted">Install it on a tablet to show a screen there.</p>
        <a v-if="state.info?.playerApp" href="api/player.apk">
          Download the player app ({{ state.info.playerApp }})
        </a>
        <a v-else :href="playerReleaseUrl(state.info?.version)" target="_blank" rel="noopener">
          Download the player app from GitHub
        </a>
      </section>
    </div>
  </main>
</template>

<style scoped>
.tools-page {
  flex: 1;
  min-height: 0;
  display: flex;
}

.tools {
  flex: 0 0 230px;
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 16px 12px;
  overflow-y: auto;
  border-right: 1px solid var(--line);
  background: #191a1c;
}

.tools button {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border-color: transparent;
  background: transparent;
  text-align: left;
}

.tools button:hover {
  background: #26282b;
}

.tools button[aria-current] {
  background: #203853;
  color: #9acaff;
}

.running {
  margin-left: auto;
  color: #94efbd;
}

.tool {
  flex: 1;
  min-width: 0;
  overflow: hidden auto;
  padding: 20px 24px;
  scrollbar-width: thin;
  scrollbar-color: #4c4e52 transparent;
}

.tool section:not(.card) {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 12px;
}

.wide {
  align-self: stretch;
}

h1 {
  font-size: 24px;
}

p {
  margin: 0;
}

a {
  color: #86bbff;
}

@media (max-width: 900px) {
  .tools-page {
    flex-direction: column;
  }

  .tools {
    flex: none;
    border-right: 0;
    border-bottom: 1px solid var(--line);
  }
}
</style>
