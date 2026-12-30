// What the editor leaves out for a small panel, such as an ESP32 board. The add-on says which devices are panels
// (`PlayerStatus.panel`) and what they can draw (`Info.panelSupport`); nothing else in the editor decides that.
//
// Settings and choices of a screen are only hidden while panels alone show it. Nothing is changed or deleted, so they
// are back as soon as a tablet shows it too.

import { newComponent } from './nodes'
import type { Node, Page, PanelSupport, PlayerStatus, TapType, Tile } from './types'
import { domainOf } from './types'
import { playersOf, state } from '../store'

/** The devices that do what only the Android app does: the notification shade, intercom, ADB, and naming themselves. */
export const withoutPanels = (players: PlayerStatus[]): PlayerStatus[] =>
  players.filter(player => !player.panel)

/** Whether panels alone show the screen. Not for a screen that nothing shows. */
export function isForPanelsOnly(screenId: string): boolean {
  const players = playersOf(screenId)
  return players.length > 0 && players.every(player => player.panel)
}

/** Whether a panel shows the screen, alone or beside tablets. */
export const isOnPanel = (screenId: string): boolean => playersOf(screenId).some(player => player.panel)

/** Panels showing the screen whose firmware is from before they could scroll. */
const withoutScrolling = (screenId: string): PlayerStatus[] =>
  playersOf(screenId).filter(player => player.panel && !player.panelScroll)

/** What to offer on a screen: null is everything, as a tablet draws it all. */
export function offeredOn(screenId: string): PanelSupport | null {
  return (isForPanelsOnly(screenId) && state.info?.panelSupport) || null
}

export function drawsTile(
  support: PanelSupport,
  tile: Pick<Tile, 'entityId' | 'kind' | 'full'> & { options?: Tile['options'] },
): boolean {
  if (tile.full || support.tileOptions.some(option => tile.options?.[option] === 'true')) return false
  // A kind that is an entity's domain too, as `sensor`, is in both lists.
  if (tile.kind) return support.tileKinds.includes(tile.kind)
  return support.tileDomains.includes(domainOf(tile) ?? '')
}

export function drawsNode(support: PanelSupport, node: Pick<Node, 'type' | 'tile'>): boolean {
  if (node.type === 'tile' && node.tile) return drawsTile(support, node.tile)
  return support.components.includes(node.type)
}

/** Whether the palette's component [id] works on a panel: it is drawn, and is not about something that is dropped. */
export function offersComponent(support: PanelSupport, id: string): boolean {
  const node = newComponent(id)
  return !!node && drawsNode(support, node) && !support.droppedProps.some(name => name in node.props)
}

/**
 * Whether to offer the tap [type] on something that is a [kind]. Only the app opens a web page, and a panel cannot
 * show every card. The tap in use stays, or its list would show nothing.
 */
export function offersTap(
  support: PanelSupport | null,
  type: TapType,
  current?: TapType,
  kind = '',
): boolean {
  if (!support || type === current) return true
  if (type === 'card') return !support.kindsWithoutCard.includes(kind)
  return type !== 'url'
}

/** What to say about a component that a panel showing this screen does not draw or scroll, or undefined. */
export function nodeNote(screenId: string, node: Node): string | undefined {
  const support = state.info?.panelSupport
  if (!support || !isOnPanel(screenId)) return undefined
  if (!drawsNode(support, node)) return 'An ESP32 panel cannot draw this. It leaves an empty space here.'
  if (node.props.scroll !== 'true') return undefined
  const names = withoutScrolling(screenId).map(player => player.name)
  if (!names.length) return undefined
  return `This does not scroll on ${names.join(', ')} yet. Update the panel's firmware, or what does not fit is cut off.`
}

/** What to say beside the Wi-Fi signal of the top bar while a panel showing this screen leaves it out, or undefined. */
export function wifiNote(screenId: string): string | undefined {
  const names = playersOf(screenId)
    .filter(player => player.panel && !player.panelSignal)
    .map(player => player.name)
  if (!names.length) return undefined
  return `This does not show on ${names.join(', ')} yet. Update the panel's firmware first.`
}

/** The same for a tile of a grid page. */
export function tileNote(screenId: string, page: Page, tile: Tile): string | undefined {
  const support = state.info?.panelSupport
  if (!support || !isOnPanel(screenId)) return undefined
  if (!drawsTile(support, tile)) return 'An ESP32 panel cannot draw this tile and leaves it out.'
  const drawn = page.tiles.filter(entry => drawsTile(support, entry))
  if (drawn.indexOf(tile) < support.maxTiles) return undefined
  return `An ESP32 panel draws only the first ${support.maxTiles} tiles of a grid page, so it leaves this one out.`
}
