// What the canvas of a free-form page needs from Home Assistant besides the listed entities: rendered templates,
// attributes, and the states of entities the list leaves out. The add-on answers with what it has.

import { walk } from './nodes'
import type { Condition, EntityInfo, Node } from './types'

export interface ReadingsRequest {
  templates: string[]
  entityIds: string[]
  attributes: Record<string, string[]>
}

export interface Readings {
  templates: Record<string, string>
  states: Record<string, string>
  attributes: Record<string, Record<string, string>>
}

export const NO_READINGS: Readings = { templates: {}, states: {}, attributes: {} }

/** The attribute a climate shows as its value: its target, as `EntityPresenter.valueOf` in the add-on. */
export const CLIMATE_TARGET = 'temperature'

function conditionsOf(node: Node): Condition[] {
  return [
    ...(node.showWhen ?? []),
    ...(node.colorWhen ?? []).map(rule => rule.condition),
    ...(node.textWhen ?? []).map(rule => rule.condition),
  ]
}

/** Everything to ask the add-on for so that the pages under [roots] can be drawn, given the [listed] entities. */
export function readingsFor(roots: Node[], listed: { has(entityId: string): boolean }): ReadingsRequest {
  const templates = new Set<string>()
  const entityIds = new Set<string>()
  const attributes = new Map<string, Set<string>>()
  const addAttribute = (entityId: string, attribute: string) =>
    attributes.set(entityId, (attributes.get(entityId) ?? new Set()).add(attribute))

  for (const root of roots) {
    for (const node of walk(root)) {
      const bind = node.bind
      if (!bind && node.type === 'text' && node.props.template?.trim()) templates.add(node.props.template)
      if (bind?.format === 'attribute' && bind.attribute) addAttribute(bind.entityId, bind.attribute)
      if (bind?.format === 'value' && bind.entityId.startsWith('climate.'))
        addAttribute(bind.entityId, CLIMATE_TARGET)
      for (const condition of conditionsOf(node)) {
        const entityId = condition.entityId?.trim() || bind?.entityId
        if (!entityId) continue
        const attribute = condition.attribute?.trim()
        if (attribute) addAttribute(entityId, attribute)
        if (!listed.has(entityId)) entityIds.add(entityId)
      }
    }
  }
  return {
    templates: [...templates],
    entityIds: [...entityIds],
    attributes: Object.fromEntries([...attributes].map(([entityId, names]) => [entityId, [...names]])),
  }
}

export function isEmptyRequest(request: ReadingsRequest): boolean {
  return (
    !request.templates.length && !request.entityIds.length && !Object.keys(request.attributes).length
  )
}

/** What the rules are tested against: the entities as the canvas shows them, and the add-on's [readings]. */
export interface CanvasStates {
  entities: ReadonlyMap<string, EntityInfo>
  readings: Readings
}

/** The state of [entityId], or undefined when Home Assistant has none. */
export function stateIn({ entities, readings }: CanvasStates, entityId: string): string | undefined {
  return entities.get(entityId)?.state ?? readings.states[entityId]
}
