import { ref } from 'vue'

/** Home page arrangement. The screen editor stays on the one preview-first shell. */
export type DashboardLayout = 'current' | 'new'

const STORAGE_KEY = 'rs.dashboardLayout'

function storedLayout(): DashboardLayout {
  try {
    if (typeof localStorage === 'undefined') return 'current'
    return localStorage.getItem(STORAGE_KEY) === 'new' ? 'new' : 'current'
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
