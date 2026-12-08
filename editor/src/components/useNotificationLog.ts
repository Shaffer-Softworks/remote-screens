import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { api } from '../api'
import {
  DEFAULT_LOG_SETTINGS,
  lastSeen,
  markSeen,
  unseenCount,
  type LoggedNotification,
  type NotificationLogSettings,
} from '../model/notificationLog'

const POLL_MS = 5000

/** The whole log, shared by the tab's badge and the Notifications view. */
const entries = ref<LoggedNotification[]>([])
const settings = ref<NotificationLogSettings>({ ...DEFAULT_LOG_SETTINGS })
/** Bumped whenever a poll finds the log changed, so a filtered view asks again. */
const revision = ref(0)
const seenAt = ref(lastSeen())
let fingerprint = ''
let users = 0
let polling: ReturnType<typeof setInterval> | undefined

async function refreshLog(): Promise<void> {
  try {
    const response = await api.notificationLog()
    const next = JSON.stringify(response)
    settings.value = response.settings
    if (next === fingerprint) return
    fingerprint = next
    entries.value = response.entries
    revision.value += 1
  } catch {
    // An older add-on has no log; the next poll tries again.
  }
}

/** Polls the notification log while any dashboard part that needs it is on screen. */
export function useNotificationLog() {
  onMounted(() => {
    users += 1
    if (users === 1) {
      void refreshLog()
      polling = setInterval(refreshLog, POLL_MS)
    }
  })
  onBeforeUnmount(() => {
    users -= 1
    if (users === 0 && polling) {
      clearInterval(polling)
      polling = undefined
    }
  })

  const unseen = computed(() => unseenCount(entries.value, seenAt.value))

  function markAllSeen(): void {
    const newest = Math.max(Date.now(), ...entries.value.map(entry => entry.at))
    seenAt.value = newest
    markSeen(newest)
  }

  return { entries, settings, revision, unseen, refreshLog, markAllSeen }
}
