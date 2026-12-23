<script setup lang="ts">
// Grips on the edges of the selected component of a free-form page. They lie over the canvas, so that the page
// itself is drawn as the tablet draws it. The Layout settings do the same without a mouse.
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { resizeNode, startResize, type ResizeStart } from '../../model/resizeNode'
import type { Node } from '../../model/types'

const props = defineProps<{
  node: Node
  device: { w: number; h: number }
}>()

type Grip = 'right' | 'bottom' | 'corner'
const GRIPS: { grip: Grip; title: string }[] = [
  { grip: 'right', title: 'Drag to change the width' },
  { grip: 'bottom', title: 'Drag to change the height' },
  { grip: 'corner', title: 'Drag to change the size' },
]

const selectedNode = computed(() => props.node)
const overlay = ref<HTMLElement>()
/** Where the component is in the canvas, and the part of the canvas that shows. */
const place = ref<{ left: number; top: number; w: number; h: number } | null>(null)
const shownArea = ref({ left: 0, top: 0, w: 0, h: 0 })
/** A component smaller than this on screen, in pixels, would be hidden by three grips, so it gets the corner only. */
const ROOM_FOR_ALL = 72
const grips = computed(() => {
  const small = !place.value || Math.min(place.value.w, place.value.h) < ROOM_FOR_ALL
  return small ? GRIPS.filter(entry => entry.grip === 'corner') : GRIPS
})
/** Screen pixels to a dp. */
let scale = 1
let frame = 0

const drawnNode = () =>
  overlay.value?.parentElement?.querySelector<HTMLElement>('.open-page .node.selected:not(.root)')

// The component moves with the zoom, the scrolling and every edit around it, and nothing reports them all.
function follow(): void {
  frame = requestAnimationFrame(follow)
  const drawn = drawnNode()
  const canvas = drawn?.closest('.design')
  const host = overlay.value?.parentElement
  if (!drawn || !canvas || !host || !drawn.offsetWidth) {
    place.value = null
    return
  }
  const origin = host.getBoundingClientRect()
  const area = canvas.getBoundingClientRect()
  const box = drawn.getBoundingClientRect()
  scale = box.width / drawn.offsetWidth
  shownArea.value = {
    left: area.left - origin.left,
    top: area.top - origin.top,
    w: area.width,
    h: area.height,
  }
  place.value = { left: box.left - area.left, top: box.top - area.top, w: box.width, h: box.height }
}
onMounted(follow)
onBeforeUnmount(() => cancelAnimationFrame(frame))

let drag: { grip: Grip; x: number; y: number; start: ResizeStart } | null = null

function grab(event: PointerEvent, grip: Grip): void {
  const drawn = drawnNode()
  if (event.button !== 0 || !drawn) return
  const start = startResize(selectedNode.value, { w: drawn.offsetWidth, h: drawn.offsetHeight })
  drag = { grip, x: event.clientX, y: event.clientY, start }
  ;(event.currentTarget as HTMLElement).setPointerCapture(event.pointerId)
}

function pull(event: PointerEvent): void {
  if (!drag) return
  const w = (event.clientX - drag.x) / scale
  const h = (event.clientY - drag.y) / scale
  if (!w && !h) return
  const by = {
    ...(drag.grip === 'bottom' ? {} : { w }),
    ...(drag.grip === 'right' ? {} : { h }),
  }
  resizeNode(selectedNode.value, drag.start, by, props.device)
}

function spot(grip: Grip): { left: string; top: string } {
  const { left, top, w, h } = place.value!
  return {
    left: `${left + (grip === 'bottom' ? w / 2 : w)}px`,
    top: `${top + (grip === 'right' ? h / 2 : h)}px`,
  }
}
</script>

<template>
  <div
    ref="overlay"
    class="grips"
    :style="{
      left: `${shownArea.left}px`,
      top: `${shownArea.top}px`,
      width: `${shownArea.w}px`,
      height: `${shownArea.h}px`,
    }"
    aria-hidden="true"
  >
    <template v-if="place">
      <span
        v-for="entry in grips"
        :key="entry.grip"
        class="grip"
        :class="entry.grip"
        :title="entry.title"
        :style="spot(entry.grip)"
        @pointerdown="grab($event, entry.grip)"
        @pointermove="pull"
        @pointerup="drag = null"
        @pointercancel="drag = null"
      />
    </template>
  </div>
</template>

<style scoped>
.grips {
  position: absolute;
  overflow: hidden;
  pointer-events: none;
}

.grip {
  position: absolute;
  width: 12px;
  height: 12px;
  border: 2px solid #14e1ba;
  border-radius: 3px;
  background: #0f1a18;
  transform: translate(-50%, -50%);
  pointer-events: auto;
  touch-action: none;
}

.right {
  height: 20px;
  cursor: ew-resize;
}

.bottom {
  width: 20px;
  cursor: ns-resize;
}

.corner {
  cursor: nwse-resize;
}
</style>
