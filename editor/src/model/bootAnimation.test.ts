import { describe, expect, it } from 'vitest'
import {
  MAX_FRAMES, logoFrames, panelSize, placePicture, readDesc, readTrim, videoFrameCount, writeDesc,
} from './bootAnimation'

describe('desc.txt', () => {
  it('ends every line, including the last, with a newline', () => {
    const desc = { width: 1600, height: 2560, framesPerSecond: 30, parts: [
      { type: 'p' as const, count: 1, pause: 0, path: 'part0' }, { type: 'p' as const, count: 0, pause: 5, path: 'part1' },
    ] }
    const text = writeDesc(desc, '#102030')

    expect(text).toBe('1600 2560 30\np 1 0 part0 #102030\np 0 5 part1 #102030\n')
    expect(readDesc(text)).toEqual(desc)
  })

  it('reads complete, fading and unknown lines', () => {
    const desc = readDesc('800 480 15\r\nc 1 0 intro\r\nf 0 0 10 loop\r\ndynamic_colors part1\r\n')
    expect(desc.parts.map(part => [part.type, part.path])).toEqual([['c', 'intro'], ['p', 'loop']])
  })

  it('refuses a file without a size or parts', () => {
    expect(() => readDesc('hello')).toThrow('width')
    expect(() => readDesc('800 480 30\n')).toThrow('no parts')
  })

  it('reads trim.txt', () => {
    expect(readTrim('10x20+3+4\nbad\n')).toEqual([{ width: 10, height: 20, x: 3, y: 4 }])
  })
})

describe('boot animation frames', () => {
  const landscape = { width: 2560, height: 1600 }

  it('swaps the sides only for a quarter turn', () => {
    expect(panelSize(landscape, 90)).toEqual({ width: 1600, height: 2560 })
    expect(panelSize(landscape, 270)).toEqual({ width: 1600, height: 2560 })
    expect(panelSize(landscape, 180)).toEqual(landscape)
  })

  it('centres a picture, whole or filling the frame', () => {
    const square = { width: 100, height: 100 }
    expect(placePicture(square, landscape, 'contain')).toEqual({ x: 480, y: 0, width: 1600, height: 1600 })
    expect(placePicture(square, landscape, 'cover')).toEqual({ x: 0, y: -480, width: 2560, height: 2560 })
    expect(placePicture(square, landscape, 'contain', 0.5)).toEqual({ x: 880, y: 400, width: 800, height: 800 })
  })

  it('fades a logo in fully, and pulses it without a jump at the repeat', () => {
    const fade = logoFrames('fade', 30)
    expect([fade[0].opacity, fade[fade.length - 1].opacity]).toEqual([0, 1])

    const pulse = logoFrames('pulse', 30)
    expect(pulse).toHaveLength(60)
    expect(pulse[0]).toEqual({ opacity: 1, scale: 1 })
    expect(pulse[59].opacity).toBeCloseTo(pulse[1].opacity)
    expect(logoFrames('still', 30)).toHaveLength(1)
  })

  it('limits a long video', () => {
    expect(videoFrameCount(2, 15)).toBe(30)
    expect(videoFrameCount(60, 30)).toBe(MAX_FRAMES)
    expect(videoFrameCount(0.01, 30)).toBe(1)
  })
})
