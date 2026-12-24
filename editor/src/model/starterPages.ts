// The ready-made free-form pages: Home, Room and Climate, each laid out for a wide and a narrow screen. They are
// ordinary components with nothing linked. Every caption that starts with "Link" says what to pick there, and once
// it is linked itself it shows that entity's state in place of the words.

import { NARROW } from './grid'
import { newNode, newRoot } from './nodes'
import { newPageId } from './pages'
import type { Node, NodeType, Page } from './types'

export type StarterKind = 'home' | 'room' | 'climate'

/** What an add-page button asks for: an empty page of either layout, or a starter page. */
export type NewPageKind = 'free' | 'grid' | StarterKind

export interface StarterPage {
  kind: StarterKind
  title: string
  icon: string
}

export const STARTER_PAGES: StarterPage[] = [
  { kind: 'home', title: 'Home', icon: 'home' },
  { kind: 'room', title: 'Room', icon: 'sofa' },
  { kind: 'climate', title: 'Climate', icon: 'thermostat' },
]

const GAP = 12
const ROW_HEIGHT = 76
const CARD_PADDING = 16
const TAB_STRIP = 36
const TAB_GAP = 12
const TAB_ROWS = 3

interface Look {
  props?: Record<string, string>
  size?: Partial<Node['size']>
  style?: Partial<Node['style']>
}

function make(type: NodeType, look: Look = {}, children: Node[] = []): Node {
  const node = newNode(type)
  Object.assign(node.props, look.props)
  Object.assign(node.size, look.size)
  Object.assign(node.style, look.style)
  node.children = children
  return node
}

const words = (text: string, look: Record<string, string> = {}): Node =>
  make('text', { props: { text, ...look }, size: { width: 'fill' } })
const title = (text: string): Node => words(text, { fontSize: '18', weight: '600' })
const caption = (text: string): Node => words(text, { fontSize: '13', color: 'ink_soft' })

/** A panel [height] dp tall. Its parts have heights of their own: in a scroller, a filling part would stretch it. */
function panel(label: string, height: number, children: Node[]): Node {
  return make(
    'column',
    {
      props: { gap: '8', label },
      size: { width: 'fill', height: `dp:${height}` },
      style: { padding: CARD_PADDING, corner: 16, background: 'card', border: 1, borderColor: 'card_edge' },
    },
    children,
  )
}

/** One line of a list: an icon, a name over what to link, then its [controls]. */
function line(icon: string, name: string, hint: string, controls: Node[]): Node {
  const names = make(
    'column',
    { props: { gap: '2' }, size: { width: 'weight:1' } },
    [words(name, { weight: '500' }), caption(hint)],
  )
  return make(
    'row',
    {
      props: { gap: '12', label: name },
      size: { width: 'fill', height: `dp:${ROW_HEIGHT}` },
      style: { padding: 12, corner: 16, background: 'card', border: 1, borderColor: 'card_edge' },
    },
    [make('icon', { props: { icon, size: '28', color: 'ink_soft' } }), names, ...controls],
  )
}

const slider = (): Node =>
  make('slider', { size: { width: 'weight:1', height: 'dp:28' }, style: { corner: 14, background: 'track' } })
const toggle = (): Node => make('switch')

const lights = (names: string[], icon: string): Node[] =>
  names.map(name => line(icon, name, 'Link a light', [slider(), toggle()]))

/** Buttons side by side, each to be linked or given an action. */
function buttons(names: string[], icon: string): Node {
  return make(
    'row',
    { props: { gap: '10' }, size: { width: 'fill', height: 'dp:52' } },
    names.map(name =>
      make('button', { props: { text: name, icon }, size: { width: 'weight:1', height: 'fill' } }),
    ),
  )
}

/** A tab's content. On a wide screen it scrolls when it is taller than the tab. */
function tab(label: string, narrow: boolean, children: Node[]): Node {
  return make(
    'column',
    {
      props: { gap: '10', label, ...(narrow ? {} : { scroll: 'true' }) },
      size: { width: 'fill', height: 'fill' },
    },
    children,
  )
}

/** Tabs that fill a wide screen's column. A narrow page scrolls as a whole, so there they are as tall as their rows. */
function tabs(narrow: boolean, children: Node[]): Node {
  const rows = TAB_ROWS * ROW_HEIGHT + (TAB_ROWS - 1) * 10
  return make(
    'tabs',
    {
      props: {
        labels: children.map(child => child.props.label).join(','),
        gap: `${TAB_GAP}`,
        body: 'below',
      },
      size: { width: 'fill', height: narrow ? `dp:${TAB_STRIP + TAB_GAP + rows}` : 'fill' },
    },
    children,
  )
}

const centred = (node: Node): Node => {
  node.props.place = 'center'
  return node
}

const dial = (size: number): Node => centred(make('dial', { props: { size: `${size}`, color: 'accent' } }))

function homeParts(narrow: boolean): [Node[], Node[]] {
  const now = panel('Clock and weather', 352, [
    make('clock', { props: { show: 'both', fontSize: '56' }, size: { width: 'fill' } }),
    make('weather', { size: { width: 'fill', height: 'dp:104' } }),
    caption('Link your weather here, above and below'),
    make('forecast', { props: { days: '4' }, size: { width: 'fill', height: 'dp:72' } }),
  ])
  const next = panel('Next up', 244, [
    title('Next up'),
    make('nextevent', { size: { width: 'fill', height: 'dp:180' } }),
  ])
  const scenes = tab('Scenes', narrow, [
    caption('Link each button to a scene'),
    buttons(['Scene 1', 'Scene 2'], 'palette-outline'),
    buttons(['Scene 3', 'Scene 4'], 'palette-outline'),
  ])
  const cameras = tab('Cameras', narrow, [
    caption('Link each picture to a camera'),
    make(
      'row',
      { props: { gap: '10' }, size: { width: 'fill', height: 'dp:180' } },
      [1, 2].map(() =>
        make('image', { size: { width: 'weight:1', height: 'fill' }, style: { corner: 12 } }),
      ),
    ),
  ])
  const allOff = make(
    'row',
    { props: { gap: '12', label: 'All off' }, size: { width: 'fill', height: 'dp:52' } },
    [
      caption('Give All off an action, such as light.turn_off'),
      make('button', { props: { text: 'All off', icon: 'power' }, size: { height: 'dp:48' } }),
    ],
  )
  return [
    [now, next],
    [
      tabs(narrow, [
        tab('Rooms', narrow, lights(['Room 1', 'Room 2', 'Room 3'], 'sofa')),
        scenes,
        cameras,
      ]),
      allOff,
    ],
  ]
}

function roomParts(narrow: boolean): [Node[], Node[]] {
  const heating = panel('Heating', 324, [
    title('Heating'),
    caption('Link a thermostat'),
    dial(180),
  ])
  const playing = panel('Now playing', 188, [
    caption('Link a media player'),
    make('mediabar', { size: { width: 'fill', height: 'dp:124' } }),
  ])
  const blinds = ['Blind 1', 'Blind 2'].map(name =>
    line('blinds', name, 'Link a blind', [make('keys', { props: { size: '40' } })]),
  )
  const devices = ['Device 1', 'Device 2', 'Device 3'].map(name =>
    line('power-socket-eu', name, 'Link a switch', [toggle()]),
  )
  return [
    [heating, playing],
    [
      words('Room', { fontSize: '28', weight: '600' }),
      tabs(narrow, [
        tab('Lights', narrow, lights(['Light 1', 'Light 2', 'Light 3'], 'lightbulb-outline')),
        tab('Blinds', narrow, blinds),
        tab('Devices', narrow, devices),
      ]),
      caption('Link each button to a scene'),
      buttons(['Scene 1', 'Scene 2', 'Scene 3'], 'palette-outline'),
    ],
  ]
}

function climateParts(narrow: boolean): [Node[], Node[]] {
  const heating = panel('Thermostat', 420, [
    title('Thermostat'),
    caption('Link a thermostat, in the dial and the mode bar'),
    dial(220),
    make('choices', { props: { label: 'Heat, cool or off' }, size: { width: 'fill', height: 'dp:44' } }),
  ])
  const readings = [
    line('water-percent', 'Humidity', 'Link a humidity sensor', []),
    line('thermometer', 'Outside', 'Link a temperature sensor', []),
    line('fan', 'Fan', 'Link a fan', [toggle()]),
  ]
  const graph = panel('Temperature today', narrow ? 220 : 260, [
    title('Temperature today'),
    caption('Link a temperature sensor'),
    make('graph', { props: { hours: '24', color: 'accent' }, size: { width: 'fill', height: `dp:${narrow ? 130 : 170}` } }),
  ])
  const rooms = ['Room 1', 'Room 2', 'Room 3'].map(name =>
    line('home-thermometer-outline', name, 'Link a thermostat', [make('stepper')]),
  )
  return [
    [heating, ...readings],
    [graph, ...rooms],
  ]
}

const PARTS: Record<StarterKind, (narrow: boolean) => [Node[], Node[]]> = {
  home: homeParts,
  room: roomParts,
  climate: climateParts,
}

/** The components of a starter page for a screen [widthDp] wide: two columns, or one that scrolls when narrow. */
export function starterRoot(kind: StarterKind, widthDp: number): Node {
  const narrow = widthDp < NARROW
  const [first, second] = PARTS[kind](narrow)
  const root = newRoot()
  if (narrow) {
    root.style.padding = GAP
    root.props = { gap: `${GAP}`, scroll: 'true' }
    root.children = [...first, ...second]
    return root
  }
  // The tabs fill what the rest of their column leaves, so a column with tabs is not a scroller itself.
  const column = (weight: number, children: Node[]) =>
    make(
      'column',
      {
        props: {
          gap: `${GAP}`,
          ...(children.some(child => child.type === 'tabs') ? {} : { scroll: 'true' }),
        },
        size: { width: `weight:${weight}`, height: 'fill' },
      },
      children,
    )
  root.type = 'row'
  root.props = { gap: '16' }
  root.children = [column(2, first), column(3, second)]
  return root
}

/** [wanted], or with the first free number after it when a page already has that title. */
export function freeTitle(wanted: string, pages: Pick<Page, 'title'>[]): string {
  const taken = new Set(pages.map(page => page.title.trim().toLowerCase()))
  let shown = wanted
  for (let number = 2; taken.has(shown.toLowerCase()); number++) shown = `${wanted} ${number}`
  return shown
}

/** A new page of [kind] for a screen [widthDp] wide that already has [pages]. */
export function starterPage(kind: StarterKind, widthDp: number, pages: Page[]): Page {
  const starter = STARTER_PAGES.find(entry => entry.kind === kind)!
  return {
    id: newPageId(),
    title: freeTitle(starter.title, pages),
    icon: starter.icon,
    tiles: [],
    root: starterRoot(kind, widthDp),
  }
}
