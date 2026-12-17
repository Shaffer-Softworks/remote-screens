// Show-when and colour-when rules on tiles and components (Layout.kt `Condition`, `ColorRule`). The add-on works
// them out from Home Assistant states; the editor only edits and describes them.

import type { ColorRule, ColorTarget, Condition, ConditionOp, TextRule } from './types'

export const OPS: { op: ConditionOp; label: string }[] = [
  { op: 'on', label: 'is on' },
  { op: 'off', label: 'is off' },
  { op: 'is', label: 'is' },
  { op: 'is_not', label: 'is not' },
  { op: 'above', label: 'is above' },
  { op: 'below', label: 'is below' },
  { op: 'unavailable', label: 'is unavailable' },
]

const WITH_VALUE: ConditionOp[] = ['is', 'is_not', 'above', 'below']

/** Whether [op] compares with a value the user types. */
export function needsValue(op: ConditionOp): boolean {
  return WITH_VALUE.includes(op)
}

/** Whether [op] compares numbers. */
export function isNumeric(op: ConditionOp): boolean {
  return op === 'above' || op === 'below'
}

export function newCondition(): Condition {
  return { op: 'on' }
}

/** What a component's colour rule can paint, in the order the editor offers them. */
export const COLOR_TARGETS: { target: ColorTarget; label: string }[] = [
  { target: 'background', label: 'Background' },
  { target: 'color', label: 'Text or icon colour' },
  { target: 'border', label: 'Border' },
]

/** A colour rule to start from: red while the tile's own entity is on. */
export function newColorRule(): ColorRule {
  return { condition: newCondition(), color: 'red' }
}

/** A component's colour rule to start from: a green background while its entity is on. */
export function newComponentColorRule(): ColorRule {
  return { condition: newCondition(), color: 'green', target: 'background' }
}

/** One line for [condition], such as "sensor.kitchen above 30" or "this tile is on". */
export function describe(condition: Condition, own = 'this tile'): string {
  const subject = condition.entityId?.trim() || own
  const what = condition.attribute?.trim() ? `${subject} ${condition.attribute.trim()}` : subject
  const label = OPS.find(entry => entry.op === condition.op)?.label ?? condition.op
  return needsValue(condition.op)
    ? `${what} ${label} ${condition.value ?? ''}`.trim()
    : `${what} ${label}`
}

/**
 * What is wrong with [condition], or undefined when the add-on can work it out. [hasOwn] says whether there is an
 * entity of its own to test when the condition names none.
 */
export function problemOf(condition: Condition, hasOwn: boolean): string | undefined {
  if (!condition.entityId?.trim() && !hasOwn) return 'Choose an entity'
  if (needsValue(condition.op) && !condition.value?.trim()) return 'Give a value to compare with'
  if (isNumeric(condition.op) && Number.isNaN(Number(condition.value))) return 'Give a number'
  return undefined
}

/** A text rule to start from: other words while the component's own entity is on. */
export function newTextRule(): TextRule {
  return { condition: newCondition(), text: '' }
}
