// Turning a component that shows an entity into another kind of control for the same entity: a light's tile into a
// switch, say, or a slider. What both kinds can hold is kept.

import { CATALOGUE } from '../generated/catalogue'
import { newNode } from './nodes'
import { newTile } from './tiles'
import type { EntityInfo, Node, NodeType, TapAction } from './types'

export type ShownAs = 'tile' | 'button' | 'switch' | 'slider' | 'gauge'

export const SHOWN_AS: { type: ShownAs; label: string; icon: string }[] = [
  { type: 'tile', label: 'Tile', icon: 'view-grid-outline' },
  { type: 'button', label: 'Button', icon: 'gesture-tap-button' },
  { type: 'switch', label: 'Switch', icon: 'toggle-switch-outline' },
  { type: 'slider', label: 'Slider', icon: 'tune-variant' },
  { type: 'gauge', label: 'Gauge', icon: 'gauge' },
]

/** The domains whose level a slider sets, as the add-on's `sliderVerb` has them. */
const SLIDER_DOMAINS = ['light', 'fan', 'cover', 'media_player', 'number', 'input_number']
/** The domains that have a level to read besides those; any other entity needs a number as its state. */
const LEVEL_DOMAINS = [...SLIDER_DOMAINS, 'humidifier', 'valve', 'water_heater']

const isShownAs = (type: NodeType): type is ShownAs => SHOWN_AS.some(way => way.type === type)

export function shownEntityId(node: Node): string | undefined {
  return node.type === 'tile' ? node.tile?.entityId : node.bind?.entityId
}

/** The controls [node] can be turned into, its own among them, or none when there is no choice to make. */
export function waysToShow(node: Node, entity?: EntityInfo): ShownAs[] {
  const entityId = shownEntityId(node)
  if (!entityId || !isShownAs(node.type)) return []
  const domain = entityId.split('.')[0]
  const isNumber = !!entity?.state.trim() && Number.isFinite(Number(entity.state))
  const works: Record<ShownAs, boolean> = {
    tile: true,
    button: true,
    switch: !!CATALOGUE[domain]?.toggle,
    slider: SLIDER_DOMAINS.includes(domain),
    gauge: LEVEL_DOMAINS.includes(domain) || isNumber,
  }
  return SHOWN_AS.map(way => way.type).filter(type => works[type] || type === node.type)
}

/** What a tap does when it is not the usual thing for the entity. */
function ownTap(action: TapAction | undefined, usual: TapAction['type']): TapAction | undefined {
  return action && action.type !== usual ? action : undefined
}

/** Turns [node] into a [type] in place, keeping its id, entity, name, colour, taps, rules and chosen size. */
export function showAs(node: Node, type: ShownAs, entity?: EntityInfo): void {
  const entityId = shownEntityId(node)
  if (!entityId || type === node.type) return
  const { tile } = node
  const plain = newNode(node.type, tile)
  const name =
    tile?.name ?? (node.type === 'gauge' ? node.props.caption : node.props.text)?.replace(/^@name$/, '')
  const ownName = name && name !== entity?.name ? name : undefined
  const color = tile?.color ?? (node.type === 'button' ? node.props.ink : node.props.color)
  const icon = tile?.icon ?? node.props.icon
  const tap = tile ? ownTap(tile.tap, 'default') : node.tap
  const hold = tile ? ownTap(tile.hold, 'card') : node.hold

  const next = newNode(type, type === 'tile' ? newTile({ entityId }, 0, 0) : undefined)
  if (node.props.label) next.props.label = node.props.label
  if (next.tile) {
    if (ownName) next.tile.name = ownName
    if (icon) next.tile.icon = icon
    if (color) next.tile.color = color
    if (tap) next.tile.tap = tap
    if (hold) next.tile.hold = hold
  } else {
    next.bind = { entityId, format: 'state', prefix: '', suffix: '' }
    if (color) next.props[type === 'button' ? 'ink' : 'color'] = color
    if (type === 'button') {
      next.props.text = ownName ?? entity?.name ?? entityId
      if (icon) next.props.icon = icon
    }
    if (type === 'gauge') next.props.caption = ownName ?? '@name'
    if (tap) next.tap = tap
    if (hold) next.hold = hold
  }

  // A size that was only the old kind's starting size would not suit the new one.
  const width = node.size.width === plain.size.width ? next.size.width : node.size.width
  const height = node.size.height === plain.size.height ? next.size.height : node.size.height
  node.type = next.type
  node.props = next.props
  node.size = { width, height }
  for (const key of ['bind', 'tile', 'tap', 'hold'] as const) {
    if (next[key]) Object.assign(node, { [key]: next[key] })
    else delete node[key]
  }
}
