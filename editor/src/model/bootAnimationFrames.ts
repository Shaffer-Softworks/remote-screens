// Reads the pictures of a boot animation and draws them: small for the preview, at the tablet's size for the zip.

import {
  MAX_FRAMES, logoFrames, panelSize, placePicture, readDesc, readTrim, videoFrameCount, writeDesc,
  type DescPart, type LogoEffect, type PictureFit, type Rect, type Size, type Turn,
} from './bootAnimation'
import { readZip, writeStoredZip, type ZipEntry } from './storedZip'

const MAX_ARCHIVE_BYTES = 100 * 1024 * 1024
const MAX_UNPACKED_BYTES = 400 * 1024 * 1024
const VIDEO_TIMEOUT_MS = 15000
/** Seeking exactly onto a frame's edge can land on the frame before it. */
const HALF_FRAME = 0.5

/** A picture ready to draw; [release] frees its memory. */
interface Picture extends Size { image: CanvasImageSource; release(): void }
interface Frame { load(): Promise<Picture>; opacity: number; scale: number }
interface Part extends Omit<DescPart, 'path'> { frames: Frame[] }

/** What was uploaded, read into parts. [notes] are things the result will not carry over. */
export interface AnimationSource { parts: Part[]; framesPerSecond: number; size?: Size; notes: string[]; close(): void }

export interface FrameStyle { seen: Size; turn: Turn; background: string; fit: PictureFit; scale: number }

const nothing = (): void => undefined
const byName = new Intl.Collator('en', { numeric: true })

async function decode(blob: Blob): Promise<Picture> {
  const image = await createImageBitmap(blob)
  return { image, width: image.width, height: image.height, release: () => image.close() }
}

async function loadLogo(file: File): Promise<Picture> {
  const url = URL.createObjectURL(file)
  const image = new Image()
  image.src = url
  try {
    await image.decode()
  } catch {
    URL.revokeObjectURL(url)
    throw new Error(`${file.name} is not a picture this browser can read`)
  }
  // An SVG without a size of its own reports 0.
  const width = image.naturalWidth || 512
  const height = image.naturalHeight || 512
  return { image, width, height, release: () => URL.revokeObjectURL(url) }
}

export async function openLogo(file: File, effect: LogoEffect, framesPerSecond: number): Promise<AnimationSource> {
  const picture = await loadLogo(file)
  const shared: Picture = { ...picture, release: nothing }
  const frames = logoFrames(effect, framesPerSecond).map(frame => ({ ...frame, load: async () => shared }))
  return { parts: playing(frames, effect === 'pulse'), framesPerSecond, notes: [], close: picture.release }
}

export function openPictures(files: File[], framesPerSecond: number, loop: boolean): AnimationSource {
  const sorted = [...files].sort((first, second) => byName.compare(first.name, second.name))
  if (sorted.length > MAX_FRAMES) throw new Error(`Choose ${MAX_FRAMES} pictures or fewer`)
  const frames = sorted.map(file => ({ load: () => decode(file), opacity: 1, scale: 1 }))
  return { parts: playing(frames, loop), framesPerSecond, notes: [], close: nothing }
}

/** Looping repeats every frame until Android has started; otherwise they play once and the last one stays. */
function playing(frames: Frame[], loop: boolean): Part[] {
  if (loop || frames.length === 1) return [{ type: 'p', count: 0, pause: 0, frames }]
  return [
    { type: 'p', count: 1, pause: 0, frames },
    { type: 'p', count: 0, pause: 0, frames: frames.slice(-1) },
  ]
}

function videoEvent(video: HTMLVideoElement, name: 'loadeddata' | 'seeked', start: () => void): Promise<void> {
  return new Promise((resolve, reject) => {
    const finish = (action: () => void) => () => {
      clearTimeout(timer)
      video.removeEventListener(name, succeed)
      video.removeEventListener('error', fail)
      action()
    }
    const succeed = finish(resolve)
    const fail = finish(() => reject(new Error('This browser cannot read that video. Try an MP4 (H.264) or WebM.')))
    const timer = setTimeout(fail, VIDEO_TIMEOUT_MS)
    video.addEventListener(name, succeed)
    video.addEventListener('error', fail)
    start()
  })
}

export async function openVideo(file: File, framesPerSecond: number, loop: boolean): Promise<AnimationSource> {
  const url = URL.createObjectURL(file)
  const video = document.createElement('video')
  video.muted = true
  video.playsInline = true
  video.preload = 'auto'
  const close = (): void => {
    video.removeAttribute('src')
    video.load()
    URL.revokeObjectURL(url)
  }
  try {
    await videoEvent(video, 'loadeddata', () => { video.src = url })
    if (!Number.isFinite(video.duration) || !video.videoWidth) throw new Error('This video has no readable length')
  } catch (cause) {
    close()
    throw cause
  }
  const count = videoFrameCount(video.duration, framesPerSecond)
  const frames = Array.from({ length: count }, (_, index): Frame => ({
    opacity: 1,
    scale: 1,
    load: async () => {
      const time = Math.min((index + HALF_FRAME) / framesPerSecond, video.duration)
      if (video.currentTime !== time) await videoEvent(video, 'seeked', () => { video.currentTime = time })
      return { image: video, width: video.videoWidth, height: video.videoHeight, release: nothing }
    },
  }))
  const isCut = Math.floor(video.duration * framesPerSecond) > MAX_FRAMES
  return {
    parts: playing(frames, loop),
    framesPerSecond,
    notes: isCut ? [`Only the first ${Math.round(MAX_FRAMES / framesPerSecond)} seconds of the video are used.`] : [],
    close,
  }
}

/** A bootanimation.zip as it is, with every part's own repeats and pauses. */
export async function openArchive(file: File): Promise<AnimationSource> {
  if (file.size > MAX_ARCHIVE_BYTES) throw new Error('This zip is larger than 100 MB')
  const entries = await readZip(await file.arrayBuffer(), MAX_UNPACKED_BYTES)
  const descEntry = entries.find(entry => entry.name === 'desc.txt')
  if (!descEntry) {
    throw new Error(entries.some(entry => entry.name.endsWith('/desc.txt'))
      ? 'desc.txt is inside a folder. Zip the contents of the folder, not the folder itself.'
      : 'This zip has no desc.txt, so it is not a boot animation')
  }
  const decoder = new TextDecoder()
  const desc = readDesc(decoder.decode(descEntry.bytes))
  const parts = desc.parts.map((part): Part => {
    const files = entries.filter(entry => entry.name.startsWith(`${part.path}/`))
    const trimEntry = files.find(entry => entry.name === `${part.path}/trim.txt`)
    const trims = trimEntry ? readTrim(decoder.decode(trimEntry.bytes)) : []
    const frames = files.filter(entry => /\.(png|jpe?g)$/i.test(entry.name))
      .sort((first, second) => (first.name < second.name ? -1 : 1))
      .map((entry, index): Frame => ({ opacity: 1, scale: 1, load: () => placed(entry, desc, trims[index]) }))
    return { type: part.type, count: part.count, pause: part.pause, frames }
  }).filter(part => part.frames.length > 0)
  if (!parts.length) throw new Error('This boot animation has no pictures')
  return {
    parts,
    framesPerSecond: desc.framesPerSecond,
    size: { width: desc.width, height: desc.height },
    notes: entries.some(entry => /\.wav$/i.test(entry.name)) ? ['Its sound is left out.'] : [],
    close: nothing,
  }
}

/** A frame on the animation's full area: trimmed or smaller pictures go where Android would draw them. */
async function placed(entry: ZipEntry, area: Size, trim?: Rect): Promise<Picture> {
  const picture = await decode(new Blob([entry.bytes]))
  if (picture.width === area.width && picture.height === area.height) return picture
  const canvas = new OffscreenCanvas(area.width, area.height)
  const x = trim ? trim.x : (area.width - picture.width) / 2
  const y = trim ? trim.y : (area.height - picture.height) / 2
  canvas.getContext('2d')?.drawImage(picture.image, x, y)
  picture.release()
  return { image: canvas, width: area.width, height: area.height, release: nothing }
}

/** Draws [frame] on [context] for a tablet seen at [style].seen, [turn]ed, at [zoom] of its real size. */
async function drawFrame(
  context: OffscreenCanvasRenderingContext2D, frame: Frame, style: FrameStyle, turn: Turn, zoom: number,
): Promise<void> {
  const picture = await frame.load()
  const place = placePicture(picture, style.seen, style.fit, style.scale * frame.scale)
  context.resetTransform()
  context.globalAlpha = 1
  context.fillStyle = style.background
  context.fillRect(0, 0, context.canvas.width, context.canvas.height)
  context.translate(context.canvas.width / 2, context.canvas.height / 2)
  context.rotate((turn * Math.PI) / 180)
  context.scale(zoom, zoom)
  context.translate(-style.seen.width / 2, -style.seen.height / 2)
  context.globalAlpha = frame.opacity
  context.imageSmoothingQuality = 'high'
  context.drawImage(picture.image, place.x, place.y, place.width, place.height)
  picture.release()
}

function canvasFor(size: Size): OffscreenCanvasRenderingContext2D {
  const context = new OffscreenCanvas(Math.max(1, Math.round(size.width)), Math.max(1, Math.round(size.height)))
    .getContext('2d')
  if (!context) throw new Error('This browser cannot draw the frames')
  return context
}

export interface PreviewPart { count: number; pause: number; frames: ImageBitmap[] }

/** Every part as the tablet will show it, no wider or taller than [maxSide]. */
export async function drawPreview(
  source: AnimationSource, style: FrameStyle, maxSide: number, signal: AbortSignal,
): Promise<PreviewPart[]> {
  const zoom = Math.min(1, maxSide / Math.max(style.seen.width, style.seen.height))
  const context = canvasFor({ width: style.seen.width * zoom, height: style.seen.height * zoom })
  const drawn: PreviewPart[] = []
  try {
    for (const part of source.parts) {
      const frames: ImageBitmap[] = []
      drawn.push({ count: part.count, pause: part.pause, frames })
      for (const frame of part.frames) {
        signal.throwIfAborted()
        await drawFrame(context, frame, style, 0, zoom)
        frames.push(context.canvas.transferToImageBitmap())
      }
    }
    signal.throwIfAborted()
    return drawn
  } catch (cause) {
    releasePreview(drawn)
    throw cause
  }
}

export function releasePreview(parts: PreviewPart[]): void {
  for (const part of parts) for (const frame of part.frames) frame.close()
}

/** The finished bootanimation.zip. [onProgress] gets the share done, 0 to 1. */
export async function buildArchive(
  source: AnimationSource, style: FrameStyle, signal: AbortSignal, onProgress: (share: number) => void,
): Promise<Blob> {
  const size = panelSize(style.seen, style.turn)
  const context = canvasFor(size)
  const total = source.parts.reduce((sum, part) => sum + part.frames.length, 0)
  const entries: ZipEntry[] = []
  const descParts: DescPart[] = []
  let done = 0
  let bytes = 0
  for (const [partIndex, part] of source.parts.entries()) {
    const path = `part${partIndex}`
    descParts.push({ type: part.type, count: part.count, pause: part.pause, path })
    for (const [frameIndex, frame] of part.frames.entries()) {
      signal.throwIfAborted()
      await drawFrame(context, frame, style, style.turn, 1)
      const png = await context.canvas.convertToBlob({ type: 'image/png' })
      bytes += png.size
      if (bytes > MAX_ARCHIVE_BYTES) {
        throw new Error('The animation is over 100 MB. Use fewer frames, a lower speed or a shorter video.')
      }
      entries.push({
        name: `${path}/${String(frameIndex).padStart(5, '0')}.png`,
        bytes: new Uint8Array(await png.arrayBuffer()),
      })
      onProgress(++done / total)
    }
  }
  signal.throwIfAborted()
  const desc = writeDesc({ ...size, framesPerSecond: source.framesPerSecond, parts: descParts }, style.background)
  return writeStoredZip([{ name: 'desc.txt', bytes: new TextEncoder().encode(desc) }, ...entries])
}
