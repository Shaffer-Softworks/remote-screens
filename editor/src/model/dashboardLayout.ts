import { ref } from 'vue'

/**
 * Which design of the web UI this browser shows. `current` and `new` are two home pages over the same screen editor;
 * `stage` is the home page and the editor in one.
 */
export type DashboardLayout = 'current' | 'new' | 'stage'

const LAYOUTS: readonly DashboardLayout[] = ['current', 'new', 'stage']
const STORAGE_KEY = 'rs.dashboardLayout'

/** The layout a stored [value] names, or `current` for none or one nobody knows. */
export function layoutFrom(value: string | null): DashboardLayout {
  return LAYOUTS.find(layout => layout === value) ?? 'current'
}

function storedLayout(): DashboardLayout {
  try {
    if (typeof localStorage === 'undefined') return 'current'
    return layoutFrom(localStorage.getItem(STORAGE_KEY))
  } catch {
    return 'current'
  }
}

export const dashboardLayout = ref<DashboardLayout>(storedLayout())

export function chooseDashboardLayout(layout: DashboardLayout): void {
  dashboardLayout.value = layout
  try {
    localStorage.setItem(STORAGE_KEY, layout)
  } catch {
    /* The choice still applies for this visit when storage is blocked. */
  }
}
