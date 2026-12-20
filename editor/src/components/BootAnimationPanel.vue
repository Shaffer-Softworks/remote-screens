<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, shallowRef, watch } from 'vue'
import {
  isSide, panelSize, type LogoEffect, type PictureFit, type Turn,
} from '../model/bootAnimation'
import {
  buildArchive, drawPreview, openArchive, openLogo, openPictures, openVideo, releasePreview,
  type AnimationSource, type FrameStyle, type PreviewPart,
} from '../model/bootAnimationFrames'
import { infoBytes } from '../model/deviceInfo'

type SourceKind = 'logo' | 'pictures' | 'video' | 'archive'
interface Device { serial: string; state: string }

const PREVIEW_SIDE = 480
const PREVIEW_DELAY_MS = 250
/** A part that repeats until Android has started plays this often in the preview before the next one. */
const PREVIEW_REPEATS = 3
const ACCEPTED: Record<SourceKind, string> = {
  logo: 'image/*', pictures: 'image/png,image/jpeg,image/webp', video: 'video/*', archive: '.zip,application/zip',
}

const kind = ref<SourceKind>('logo')
const files = shallowRef<File[]>([])
const effect = ref<LogoEffect>('pulse')
const loop = ref(true)
const framesPerSecond = ref(30)
const background = ref('#000000')
const fit = ref<PictureFit>('contain')
const scalePercent = ref(40)
const width = ref(1280)
const height = ref(800)
const turn = ref<Turn>(0)
const devices = ref<Device[]>([])
const serial = ref('')

const source = shallowRef<AnimationSource>()
const preview = shallowRef<PreviewPart[]>([])
const canvas = ref<HTMLCanvasElement>()
const isDrawing = ref(false)
const isReadingSize = ref(false)
const progress = ref<number>()
const error = ref('')
const message = ref('')

const isSizeValid = computed(() => isSide(width.value) && isSide(height.value))
const style = computed<FrameStyle>(() => ({
  seen: { width: width.value, height: height.value },
  turn: turn.value,
  background: background.value,
  fit: kind.value === 'logo' ? 'contain' : fit.value,
  scale: kind.value === 'logo' ? scalePercent.value / 100 : 1,
}))
const panel = computed(() => panelSize(style.value.seen, turn.value))
const speed = computed(() => source.value?.framesPerSecond ?? framesPerSecond.value)

const describe = (cause: unknown): string => (cause instanceof Error ? cause.message : String(cause))

let drawing: AbortController | undefined
let building: AbortController | undefined
let redrawTimer: ReturnType<typeof setTimeout> | undefined
let animation = 0

function clearPreview(): void {
  // Stopped first: the running preview must not draw a frame that was released.
  cancelAnimationFrame(animation)
  releasePreview(preview.value)
  preview.value = []
}

function clearSource(): void {
  source.value?.close()
  source.value = undefined
  clearPreview()
}

function choose(event: Event): void {
  files.value = [...((event.target as HTMLInputElement).files ?? [])]
}

function openFiles(): Promise<AnimationSource> | AnimationSource {
  const [first] = files.value
  switch (kind.value) {
    case 'logo': return openLogo(first, effect.value, framesPerSecond.value)
    case 'pictures': return openPictures(files.value, framesPerSecond.value, loop.value)
    case 'video': return openVideo(first, framesPerSecond.value, loop.value)
    case 'archive': return openArchive(first)
  }
}

/** Reads the files again when they or their playback changed, then draws the preview. */
async function redraw(shouldReopen: boolean): Promise<void> {
  drawing?.abort()
  const controller = new AbortController()
  drawing = controller
  error.value = ''
  message.value = ''
  if (shouldReopen) clearSource()
  if (!files.value.length || !isSizeValid.value) {
    isDrawing.value = false
    return
  }
  isDrawing.value = true
  try {
    if (!source.value) {
      const opened = await openFiles()
      if (controller.signal.aborted) return opened.close()
      source.value = opened
      if (opened.size) {
        width.value = opened.size.width
        height.value = opened.size.height
        turn.value = 0
      }
    }
    const drawn = await drawPreview(source.value, style.value, PREVIEW_SIDE, controller.signal)
    clearPreview()
    preview.value = drawn
    play()
  } catch (cause) {
    if (!controller.signal.aborted) error.value = describe(cause)
  } finally {
    if (!controller.signal.aborted) isDrawing.value = false
  }
}

let shouldReopenNext = false
function scheduleRedraw(shouldReopen: boolean): void {
  // Stopped at once, so a video is never being read for two drawings.
  drawing?.abort()
  isDrawing.value = true
  shouldReopenNext ||= shouldReopen
  clearTimeout(redrawTimer)
  redrawTimer = setTimeout(() => {
    const shouldReopenNow = shouldReopenNext
    shouldReopenNext = false
    void redraw(shouldReopenNow)
  }, PREVIEW_DELAY_MS)
}

function play(): void {
  cancelAnimationFrame(animation)
  const parts = preview.value
  const timeline = parts.flatMap((part, index) => {
    const isLast = index === parts.length - 1
    const once = [...part.frames, ...Array.from({ length: part.pause }, () => part.frames[part.frames.length - 1])]
    return Array.from({ length: part.count || (isLast && parts.length === 1 ? 1 : PREVIEW_REPEATS) }, () => once).flat()
  })
  if (!timeline.length) return
  const started = performance.now()
  let shown: ImageBitmap | undefined
  const step = (now: number): void => {
    const index = Math.floor(Math.max(0, now - started) / 1000 * speed.value) % timeline.length
    const frame = timeline[index]
    const target = canvas.value
    if (target && frame !== shown) {
      if (target.width !== frame.width) target.width = frame.width
      if (target.height !== frame.height) target.height = frame.height
      target.getContext('2d')?.drawImage(frame, 0, 0)
      shown = frame
    }
    animation = requestAnimationFrame(step)
  }
  animation = requestAnimationFrame(step)
}

async function build(): Promise<void> {
  if (!source.value || isDrawing.value) return
  const controller = new AbortController()
  building = controller
  progress.value = 0
  error.value = ''
  message.value = ''
  try {
    const archive = await buildArchive(source.value, style.value, controller.signal, share => (progress.value = share))
    const url = URL.createObjectURL(archive)
    const link = document.createElement('a')
    link.href = url
    link.download = 'bootanimation.zip'
    link.click()
    setTimeout(() => URL.revokeObjectURL(url), 1000)
    message.value = `bootanimation.zip is ready: ${panel.value.width}×${panel.value.height}, ${infoBytes(archive.size)}.`
  } catch (cause) {
    if (!controller.signal.aborted) error.value = describe(cause)
  } finally {
    progress.value = undefined
  }
}

async function loadDevices(): Promise<void> {
  try {
    const response = await fetch('api/adb')
    if (!response.ok) return
    const status = (await response.json()) as { devices: Device[] }
    devices.value = status.devices.filter(device => device.state === 'device')
    if (!devices.value.some(device => device.serial === serial.value)) serial.value = devices.value[0]?.serial ?? ''
  } catch {
    // Without ADB the size is typed in.
  }
}

/** A screenshot is exactly as large as the tablet's screen. */
async function readSize(): Promise<void> {
  isReadingSize.value = true
  error.value = ''
  try {
    const response = await fetch('api/adb/screenshot', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ serial: serial.value }),
    })
    if (!response.ok) {
      const body = (await response.json().catch(() => ({}))) as { error?: string }
      throw new Error(body.error || 'Could not read the tablet’s screen size')
    }
    const screenshot = await createImageBitmap(await response.blob())
    width.value = screenshot.width
    height.value = screenshot.height
    screenshot.close()
  } catch (cause) {
    error.value = describe(cause)
  } finally {
    isReadingSize.value = false
  }
}

watch(kind, () => { files.value = [] })
watch([files, effect, loop, framesPerSecond], () => scheduleRedraw(true))
watch([width, height, background, fit, scalePercent], () => scheduleRedraw(false))
onMounted(loadDevices)
onUnmounted(() => {
  clearTimeout(redrawTimer)
  drawing?.abort()
  building?.abort()
  clearSource()
})
</script>

<template>
  <section class="card boot-animation" aria-label="Boot animation">
    <h3>Boot animation</h3>
    <p class="muted">Make the animation a tablet shows while Android starts. This builds the file; it does not change a tablet.</p>
    <fieldset :disabled="progress !== undefined" class="columns">
      <div class="settings">
        <div class="row controls">
          <label class="field">Make it from<select v-model="kind">
            <option value="logo">A logo</option>
            <option value="pictures">Pictures, one per frame</option>
            <option value="video">A video</option>
            <option value="archive">A bootanimation.zip</option>
          </select></label>
          <label class="field grow">File<input :key="kind" type="file" :accept="ACCEPTED[kind]" :multiple="kind === 'pictures'" @change="choose" /></label>
        </div>
        <div class="row controls">
          <label v-if="kind === 'logo'" class="field">Effect<select v-model="effect">
            <option value="pulse">Pulse</option>
            <option value="fade">Fade in, then stay</option>
            <option value="still">None</option>
          </select></label>
          <label v-if="kind === 'logo'" class="field">Logo size ({{ scalePercent }}%)<input v-model.number="scalePercent" type="range" min="5" max="100" :style="{ '--fill': (scalePercent - 5) / 95 }" /></label>
          <label v-if="kind === 'pictures' || kind === 'video'" class="field">Playback<select v-model="loop">
            <option :value="true">Repeat until started</option>
            <option :value="false">Once, then hold the last frame</option>
          </select></label>
          <label v-if="kind !== 'archive'" class="field">Frames per second<select v-model.number="framesPerSecond">
            <option v-for="rate in [12, 15, 24, 30]" :key="rate" :value="rate">{{ rate }}</option>
          </select></label>
          <label v-if="kind !== 'logo'" class="field">Picture<select v-model="fit">
            <option value="contain">Show all of it</option>
            <option value="cover">Fill the screen</option>
          </select></label>
          <label class="field">Background<input v-model="background" type="color" /></label>
        </div>
        <div class="row controls">
          <label class="field">Screen width<input v-model.number="width" type="number" min="16" max="8192" /></label>
          <label class="field">Screen height<input v-model.number="height" type="number" min="16" max="8192" /></label>
          <label class="field">Turn for the panel<select v-model.number="turn">
            <option :value="0">No turn</option>
            <option :value="90">90° right</option>
            <option :value="180">Upside down</option>
            <option :value="270">90° left</option>
          </select></label>
        </div>
        <div v-if="devices.length" class="row controls">
          <label class="field">Connected tablet<select v-model="serial">
            <option v-for="device in devices" :key="device.serial" :value="device.serial">{{ device.serial }}</option>
          </select></label>
          <button :disabled="isReadingSize" @click="readSize">Read its screen size</button>
        </div>
        <p class="muted">
          Enter the size as you look at the tablet. If the animation comes out sideways when it starts, its panel is
          mounted turned: choose 90° right or left. The file will be {{ panel.width }}×{{ panel.height }}.
        </p>
      </div>
      <div class="preview">
        <canvas v-show="preview.length" ref="canvas" role="img" aria-label="Boot animation preview" />
        <p v-if="!preview.length" class="muted">{{ isDrawing ? 'Reading…' : 'Choose a file to see it here.' }}</p>
      </div>
    </fieldset>
    <p v-for="note in source?.notes" :key="note" class="muted">{{ note }}</p>
    <p v-if="!isSizeValid" role="alert" class="error">Width and height must be whole numbers from 16 to 8192.</p>
    <p v-if="error" role="alert" class="error">{{ error }}</p>
    <p v-if="message" role="status">{{ message }}</p>
    <div class="row controls">
      <button class="primary" :disabled="!preview.length || isDrawing || !isSizeValid || progress !== undefined" @click="build">
        {{ progress === undefined ? 'Build and download' : `Building ${Math.round(progress * 100)}%` }}
      </button>
      <button v-if="progress !== undefined" @click="building?.abort()">Cancel</button>
    </div>
  </section>
</template>

<style scoped>
.boot-animation { margin-bottom: 14px; }
.columns { display: flex; flex-wrap: wrap; gap: 16px; border: 0; margin: 0; padding: 0; min-width: 0; }
.settings { flex: 2 1 340px; min-width: 0; }
.preview { flex: 1 1 260px; min-height: 160px; display: grid; place-items: center; border: 1px solid var(--line); border-radius: 10px; padding: 10px; }
.preview canvas { max-width: 100%; max-height: 320px; }
.controls { flex-wrap: wrap; align-items: flex-end; gap: 10px; margin-top: 12px; }
.error { color: var(--danger); }
input { max-width: 100%; }
input[type='color'] { width: 56px; height: 36px; padding: 3px; }
</style>
