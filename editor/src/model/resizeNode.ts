// Dragging the edges of a component on a free-form page.

import type { Node, NodeType } from './types'

/** How far an edge can go, in dp. */
const MIN_SIZE = 8
const STEP = 4

/** The components drawn at a size of their own, their usual size, and the least the add-on takes. */
const OWN_SIZE: Partial<Record<NodeType, { usual: number; min: number; max: number }>> = {
  icon: { usual: 32, min: 8, max: 600 },
  avatar: { usual: 56, min: 16, max: 400 },
  gauge: { usual: 140, min: 48, max: 600 },
  analog: { usual: 160, min: 48, max: 800 },
  iconbutton: { usual: 64, min: 16, max: 600 },
  switch: { usual: 30, min: 16, max: 600 },
  dial: { usual: 160, min: 80, max: 400 },
  qr: { usual: 160, min: 64, max: 400 },
  led: { usual: 16, min: 8, max: 64 },
}

export interface NodeBox {
  w: number
  h: number
}

/** The node's size as it was when the drag began. */
export interface ResizeStart extends NodeBox {
  ownSize?: number
}

const inSteps = (value: number, min: number, max: number) =>
  Math.min(Math.max(Math.round(value / STEP) * STEP, min), max)

/** What to remember of [node], drawn as large as [box], before its edges move. */
export function startResize(node: Node, box: NodeBox): ResizeStart {
  const own = OWN_SIZE[node.type]
  if (!own || node.size.width !== 'wrap' || node.size.height !== 'wrap') return { ...box }
  return { ...box, ownSize: Number(node.props.size) || own.usual }
}

/**
 * Moves the edges of [node] by [by] dp from where they were at [start], and no further than [limit]. An edge that is
 * not being dragged is absent from [by] and keeps its setting. A gauge or a switch grows as a whole.
 */
export function resizeNode(
  node: Node,
  start: ResizeStart,
  by: Partial<NodeBox>,
  limit: NodeBox,
): void {
  const own = OWN_SIZE[node.type]
  if (own && start.ownSize) {
    const growth = [
      ...(by.w === undefined ? [] : [(start.w + by.w) / Math.max(start.w, 1)]),
      ...(by.h === undefined ? [] : [(start.h + by.h) / Math.max(start.h, 1)]),
    ]
    if (growth.length)
      node.props.size = String(inSteps(start.ownSize * Math.max(...growth), own.min, own.max))
    return
  }
  if (by.w !== undefined) node.size.width = `dp:${inSteps(start.w + by.w, MIN_SIZE, limit.w)}`
  if (by.h !== undefined) node.size.height = `dp:${inSteps(start.h + by.h, MIN_SIZE, limit.h)}`
}
