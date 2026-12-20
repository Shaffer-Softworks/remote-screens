// An Android boot animation: what desc.txt says, and how a picture sits on each frame. Drawing and file reading
// are in bootAnimationFrames.ts.

export type Turn = 0 | 90 | 180 | 270
export type LogoEffect = 'pulse' | 'fade' | 'still'
export type PictureFit = 'contain' | 'cover'

export interface Size { width: number; height: number }
export interface Rect extends Size { x: number; y: number }

/** One `p` or `c` line of desc.txt. */
export interface DescPart {
  /** `c` plays to its end even when Android has finished starting; `p` stops there. */
  type: 'p' | 'c'
  /** How often it plays; 0 repeats until Android has started. */
  count: number
  /** Frames to wait after each play. */
  pause: number
  path: string
}

export interface Desc extends Size { framesPerSecond: number; parts: DescPart[] }

export const MIN_SIDE = 16
export const MAX_SIDE = 8192
export const MAX_FRAMES = 300
const PULSE_SECONDS = 2
const FADE_SECONDS = 1.5
const PULSE_MIN_OPACITY = 0.45
const PULSE_MIN_SCALE = 0.94

/** desc.txt. Its last line must end in a newline, or Android ignores that part. */
export function writeDesc(desc: Desc, background: string): string {
  const lines = desc.parts.map(part => `${part.type} ${part.count} ${part.pause} ${part.path} ${background}`)
  return [`${desc.width} ${desc.height} ${desc.framesPerSecond}`, ...lines, ''].join('\n')
}

export function readDesc(text: string): Desc {
  const lines = text.split(/\r?\n/).map(line => line.trim()).filter(Boolean)
  const [width, height, framesPerSecond] = (lines.shift() ?? '').split(/\s+/).map(Number)
  if (!isSide(width) || !isSide(height) || !(framesPerSecond > 0)) {
    throw new Error('desc.txt does not start with a width, height and speed')
  }
  const parts: DescPart[] = []
  for (const line of lines) {
    const fields = line.split(/\s+/)
    // `f` is a `p` with a fade length before its folder.
    const path = fields[0] === 'f' ? fields[4] : fields[3]
    if (!['p', 'c', 'f'].includes(fields[0]) || !path) continue
    parts.push({
      type: fields[0] === 'c' ? 'c' : 'p',
      count: Math.max(0, Number.parseInt(fields[1]) || 0),
      pause: Math.max(0, Number.parseInt(fields[2]) || 0),
      path,
    })
  }
  if (!parts.length) throw new Error('desc.txt lists no parts')
  return { width, height, framesPerSecond, parts }
}

export function isSide(side: number): boolean {
  return Number.isInteger(side) && side >= MIN_SIDE && side <= MAX_SIDE
}

/** The size Android draws at: the [seen] size, on its side when the panel is a quarter turn away. */
export function panelSize(seen: Size, turn: Turn): Size {
  return turn === 90 || turn === 270 ? { width: seen.height, height: seen.width } : { ...seen }
}

/** Where a [picture] goes on [frame]: centred, whole or filling it, then [scale]d. */
export function placePicture(picture: Size, frame: Size, fit: PictureFit, scale = 1): Rect {
  const across = frame.width / picture.width
  const down = frame.height / picture.height
  const ratio = (fit === 'cover' ? Math.max(across, down) : Math.min(across, down)) * scale
  const width = picture.width * ratio
  const height = picture.height * ratio
  return { x: (frame.width - width) / 2, y: (frame.height - height) / 2, width, height }
}

export interface LogoFrame { opacity: number; scale: number }

/** The frames of a logo's [effect]. A pulse ends where it starts, so it repeats without a jump. */
export function logoFrames(effect: LogoEffect, framesPerSecond: number): LogoFrame[] {
  if (effect === 'still') return [{ opacity: 1, scale: 1 }]
  if (effect === 'fade') {
    const count = Math.max(2, Math.round(FADE_SECONDS * framesPerSecond))
    return Array.from({ length: count }, (_, index) => {
      const progress = index / (count - 1)
      return { opacity: progress * progress * (3 - 2 * progress), scale: 1 }
    })
  }
  const count = Math.max(2, Math.round(PULSE_SECONDS * framesPerSecond))
  return Array.from({ length: count }, (_, index) => {
    const strength = (1 + Math.cos((2 * Math.PI * index) / count)) / 2
    return {
      opacity: PULSE_MIN_OPACITY + (1 - PULSE_MIN_OPACITY) * strength,
      scale: PULSE_MIN_SCALE + (1 - PULSE_MIN_SCALE) * strength,
    }
  })
}

/** Frames in a video of [seconds], at most [MAX_FRAMES]. */
export function videoFrameCount(seconds: number, framesPerSecond: number): number {
  return Math.min(MAX_FRAMES, Math.max(1, Math.floor(seconds * framesPerSecond)))
}

/** `WxH+X+Y` lines of a part's trim.txt, one per frame in name order. */
export function readTrim(text: string): Rect[] {
  return text.split(/\r?\n/).flatMap(line => {
    const match = /^(\d+)x(\d+)\+(\d+)\+(\d+)$/.exec(line.trim())
    if (!match) return []
    const [width, height, x, y] = match.slice(1).map(Number)
    return [{ x, y, width, height }]
  })
}
