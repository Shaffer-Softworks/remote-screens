import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { api } from '../api'
import { DENSITIES, PRESETS, clampDp, toDp } from '../model/devices'
import {
  isScreenFile,
  packScreenBackgrounds,
  screenFile,
  screenFileName,
  screenWithoutBackgroundTokens,
  type ScreenFile,
} from '../model/screenFile'
import { withoutPanels } from '../model/panelSupport'
import type { PlayerStatus, Screen } from '../model/types'
import {
  attempt,
  integrationReminderSkipped,
  refreshLayout,
  refreshThemes,
  state,
  toast,
} from '../store'

export function useScreenDashboard(
  onEdit: (screen: Screen) => void,
  themesView: { value: { isDirty: boolean } | null },
  fileInput: { value: HTMLInputElement | null },
) {
  type MainTab = 'screens' | 'tablets' | 'tools' | 'themes' | 'notifications'
  const mainTab = ref<MainTab>('screens')
  /** Mount Themes once opened so draft/selection survive tab switches without SSR cost on the Screens home. */
  const themesOpened = ref(false)

  function confirmLeaveThemes(): boolean {
    if (themesView.value?.isDirty && !confirm('Leave this theme without saving?')) return false
    return true
  }

  function showScreens(): void {
    if (mainTab.value === 'screens') return
    if (!confirmLeaveThemes()) return
    mainTab.value = 'screens'
  }

  /** The Stage design's page of tablets. The other designs list them on the home page. */
  function showTablets(): void {
    if (mainTab.value === 'tablets') return
    if (mainTab.value === 'themes' && !confirmLeaveThemes()) return
    mainTab.value = 'tablets'
  }

  /** The Stage design's page of tools: the intercom, notifications, ADB and the player app. */
  function showTools(): void {
    if (mainTab.value === 'tools') return
    if (mainTab.value === 'themes' && !confirmLeaveThemes()) return
    mainTab.value = 'tools'
  }

  function showThemes(): void {
    themesOpened.value = true
    mainTab.value = 'themes'
  }

  function showNotifications(): void {
    if (mainTab.value === 'notifications') return
    if (mainTab.value === 'themes' && !confirmLeaveThemes()) return
    mainTab.value = 'notifications'
  }

  const screens = computed(() => state.layout?.screens ?? [])
  const waiting = computed(() => state.players.filter(player => !player.screenId))
  const adopted = computed(() => state.players.filter(player => player.screenId))
  /** Those with the Android app, for what only that does. */
  const adoptedTablets = computed(() => withoutPanels(adopted.value))

  const settingsOpen = ref(false)
  const infoDeviceId = ref<string | null>(null)
  const screenMenu = ref<string | null>(null)
  const creating = ref(false)
  const enrolling = ref(false)
  const esp32PanelsOpen = ref(false)
  const intercomOpen = ref(false)
  const adbOpen = ref(false)
  const notificationTargets = ref<string[] | null>(null)
  function notifyTablet(player: PlayerStatus): void {
    menu.value = null
    notificationTargets.value = [player.deviceId]
  }

  const reminderOpen = ref(false)
  const shouldOfferIntegrationReminder = computed(
    () =>
      !!state.info?.connected &&
      !state.info.demo &&
      state.info.integrationInstalled === false &&
      !state.layout?.preferences.integrationReminderDismissed &&
      !integrationReminderSkipped.value,
  )

  watch(
    shouldOfferIntegrationReminder,
    offer => {
      if (offer) reminderOpen.value = true
    },
    { immediate: true },
  )

  function closeIntegrationReminder(): void {
    reminderOpen.value = false
    integrationReminderSkipped.value = true
  }

  const newName = ref('')
  const newSize = ref('0')
  const customW = ref(1280)
  const customH = ref(800)
  /** 0 when the custom size is in dp, else the dpi of a size in pixels. */
  const customDpi = ref(0)

  const sizeChoices = computed(() => [
    ...waiting.value
      .filter(player => player.widthDp > 0)
      .map(player => ({
        label: `Like ${player.name} (${player.widthDp} × ${player.heightDp})`,
        w: player.widthDp,
        h: player.heightDp,
      })),
    ...PRESETS.map(preset => ({
      label: `${preset.label} (${preset.w} × ${preset.h})`,
      w: preset.w,
      h: preset.h,
    })),
    { label: 'Custom size…', w: 0, h: 0 },
  ])
  const custom = computed(() => Number(newSize.value) === sizeChoices.value.length - 1)

  async function create(): Promise<void> {
    const choice = sizeChoices.value[Number(newSize.value)] ?? sizeChoices.value[0]
    const toDesignDp = (value: number) => (customDpi.value ? toDp(value, customDpi.value) : value)
    const size = custom.value
      ? {
          w: clampDp(toDesignDp(customW.value), 1280),
          h: clampDp(toDesignDp(customH.value), 800),
        }
      : choice
    const created = await attempt(() =>
      api.createScreen(newName.value.trim() || 'Screen', { widthDp: size.w, heightDp: size.h }),
    )
    if (!created) return
    creating.value = false
    newName.value = ''
    await refreshLayout()
    onEdit(created)
  }

  async function remove(screen: Screen): Promise<void> {
    if (!confirm(`Delete ${screen.name}? Its tablets go back to waiting.`)) return
    await attempt(() => api.deleteScreen(screen.id))
    await refreshLayout()
  }

  function chooseFile(): void {
    const input = fileInput.value
    if (!input) return
    input.value = ''
    input.click()
  }

  async function importChosen(event: Event): Promise<void> {
    const input = event.target
    if (!(input instanceof HTMLInputElement)) return
    const chosen = input.files?.[0]
    input.value = ''
    if (!chosen) return
    let parsed: unknown
    try {
      parsed = JSON.parse(await chosen.text())
    } catch {
      toast('That file is not a screen')
      return
    }
    if (!isScreenFile(parsed)) {
      toast('That file is not a screen')
      return
    }
    await addCopy(parsed)
  }

  async function duplicate(screen: Screen): Promise<void> {
    await addCopy(await packedScreenFile(screen))
  }

  async function exportScreen(screen: Screen): Promise<void> {
    const file = await packedScreenFile(screen)
    const blob = new Blob([`${JSON.stringify(file, null, 2)}\n`], { type: 'application/json' })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `${screenFileName(screen.name)}.json`
    link.click()
    URL.revokeObjectURL(url)
  }

  /** Themes plus any page wallpapers, with tokens cleared from the screen payload. */
  async function packedScreenFile(screen: Screen): Promise<ScreenFile> {
    const backgrounds = await packScreenBackgrounds(screen)
    return screenFile(
      screenWithoutBackgroundTokens(screen),
      state.layout?.themes ?? [],
      undefined,
      backgrounds,
    )
  }

  async function addCopy(file: ScreenFile): Promise<void> {
    const created = await attempt(() => api.importScreen(file))
    if (!created) return
    await refreshLayout()
    await refreshThemes()
    onEdit(created)
  }

  const assign = ref<Record<string, string>>({})

  async function adopt(player: PlayerStatus): Promise<void> {
    const screenId = assign.value[player.deviceId] || screens.value[0]?.id
    if (!screenId) return toast('Make a screen first')
    await attempt(() => api.adopt(player.deviceId, screenId))
    state.players = (await attempt(api.players)) ?? state.players
  }

  async function move(player: PlayerStatus, screenId: string): Promise<void> {
    await attempt(() => api.adopt(player.deviceId, screenId))
    state.players = (await attempt(api.players)) ?? state.players
  }

  async function rename(player: PlayerStatus): Promise<void> {
    menu.value = null
    const name = prompt('Name of this tablet', player.name)?.trim()
    if (!name || name === player.name) return
    await attempt(() => api.renamePlayer(player.deviceId, name))
    state.players = (await attempt(api.players)) ?? state.players
  }

  function identify(player: PlayerStatus): void {
    attempt(() => api.identify(player.deviceId))
  }

  async function forget(player: PlayerStatus): Promise<void> {
    menu.value = null
    if (!confirm(`Unpair ${player.name}? It has to be paired again before it shows anything.`)) return
    await attempt(() => api.forgetPlayer(player.deviceId))
    state.players = (await attempt(api.players)) ?? state.players
  }

  /** The device id of the tablet whose ⋮ menu is open. */
  const menu = ref<string | null>(null)
  const closeMenu = () => {
    menu.value = null
    screenMenu.value = null
  }
  const menuKey = (event: KeyboardEvent) => {
    if (event.key === 'Escape') closeMenu()
  }
  onMounted(() => {
    window.addEventListener('click', closeMenu)
    window.addEventListener('keydown', menuKey)
  })
  onBeforeUnmount(() => {
    window.removeEventListener('click', closeMenu)
    window.removeEventListener('keydown', menuKey)
  })

  function tileCount(screen: Screen): number {
    return screen.pages.reduce((count, page) => count + page.tiles.length, 0)
  }

  function screenName(id?: string): string {
    return screens.value.find(screen => screen.id === id)?.name ?? '—'
  }

  function ago(at: number): string {
    const minutes = Math.round((Date.now() - at) / 60000)
    if (minutes < 1) return 'just now'
    if (minutes < 60) return `${minutes} min ago`
    const hours = Math.round(minutes / 60)
    if (hours < 24) return `${hours} h ago`
    const days = Math.round(hours / 24)
    return days === 1 ? 'yesterday' : `${days} days ago`
  }

  function status(player: PlayerStatus): string {
    if (player.online) return player.awake ? 'Online' : 'Standby'
    return player.lastSeen ? `Offline · ${ago(player.lastSeen)}` : 'Never connected'
  }

  return {
    mainTab,
    themesOpened,
    confirmLeaveThemes,
    showScreens,
    showTablets,
    showTools,
    showThemes,
    showNotifications,
    screens,
    waiting,
    adopted,
    adoptedTablets,
    settingsOpen,
    infoDeviceId,
    screenMenu,
    creating,
    enrolling,
    esp32PanelsOpen,
    intercomOpen,
    adbOpen,
    notificationTargets,
    notifyTablet,
    reminderOpen,
    closeIntegrationReminder,
    newName,
    newSize,
    customW,
    customH,
    customDpi,
    sizeChoices,
    custom,
    create,
    remove,
    chooseFile,
    importChosen,
    duplicate,
    exportScreen,
    assign,
    adopt,
    move,
    rename,
    identify,
    forget,
    menu,
    tileCount,
    screenName,
    status,
    DENSITIES,
  }
}
