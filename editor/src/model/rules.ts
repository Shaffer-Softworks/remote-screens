// Show-when, colour-when and text-when rules on tiles and components (Layout.kt `Condition`, `ColorRule`, `TextRule`).
// The add-on works them out for the tablets (server/.../render/Rules.kt). `holds` does the same for the canvas of a
// free-form page: keep the two in step.

import { CATALOGUE } from '../generated/catalogue'
import { stateIn, type CanvasStates } from './readings'
import type { ColorRule, ColorTarget, Condition, ConditionOp, Node, TextRule } from './types'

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

const NO_STATE = ['unavailable', 'unknown']

/** Whether [entityId] in [state] reads as on, as its tile would light up. */
export function readsAsOn(entityId: string, state: string): boolean {
  return (CATALOGUE[entityId.split('.')[0]]?.onStates ?? ['on']).includes(state)
}

/** [text] as a number, or undefined when it is not one. */
function numberOf(text: string | undefined): number | undefined {
  const trimmed = text?.trim()
  const value = Number(trimmed)
  return trimmed && !Number.isNaN(value) ? value : undefined
}

/** Whether [condition] holds in [states]. Without an entity it tests [ownEntityId]; with neither it fails. */
export function holds(condition: Condition, states: CanvasStates, ownEntityId?: string): boolean {
  const entityId = condition.entityId?.trim() || ownEntityId
  if (!entityId) return false
  const state = stateIn(states, entityId)
  const available = state !== undefined && !NO_STATE.includes(state)
  const attribute = condition.attribute?.trim()
  const reading = attribute ? states.readings.attributes[entityId]?.[attribute] : state
  const wanted = (condition.value ?? '').trim()
  const same = reading?.toLowerCase() === wanted.toLowerCase()
  const number = numberOf(reading)
  const limit = numberOf(wanted)
  switch (condition.op) {
    case 'unavailable':
      return !available
    case 'on':
      return available && readsAsOn(entityId, state)
    case 'off':
      return available && !readsAsOn(entityId, state)
    case 'is':
      return same
    case 'is_not':
      return !same
    case 'above':
      return number !== undefined && limit !== undefined && number > limit
    case 'below':
      return number !== undefined && limit !== undefined && number < limit
  }
}

/** Whether every one of [node]'s show-when conditions holds. */
export function isShown(node: Node, states: CanvasStates): boolean {
  return (node.showWhen ?? []).every(condition => holds(condition, states, node.bind?.entityId))
}

/** The words of the first of [node]'s text rules that holds, or undefined when none does. */
export function ruledText(node: Node, states: CanvasStates): string | undefined {
  return node.textWhen?.find(rule => holds(rule.condition, states, node.bind?.entityId))?.text
}

/** The outline the add-on gives a component without one when a rule colours its border (FreeForm.kt). */
const RULED_BORDER_DP = 2

/** [node] in the colours its rules give it now: for each part the first rule that holds. */
export function inRuledColors(node: Node, states: CanvasStates): Node {
  if (!node.colorWhen?.length) return node
  const colorFor = (target: ColorTarget) =>
    node.colorWhen?.find(
      rule =>
        (rule.target ?? 'background') === target && holds(rule.condition, states, node.bind?.entityId),
    )?.color
  const background = colorFor('background')
  const borderColor = colorFor('border')
  const color = colorFor('color')
  const props = { ...node.props }
  if (color) {
    props.color = color
    // A rule also wins over the colours an icon has for on and off.
    delete props.colorOn
    delete props.colorOff
  }
  return {
    ...node,
    props,
    style: {
      ...node.style,
      ...(background ? { background } : {}),
      ...(borderColor ? { borderColor, border: node.style.border || RULED_BORDER_DP } : {}),
    },
  }
}
