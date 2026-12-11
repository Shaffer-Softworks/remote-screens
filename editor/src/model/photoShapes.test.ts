import { describe, expect, it } from 'vitest'
import { IMAGE_SHAPES, PERSON_SHAPES, shapeClipPath, shapeNote } from './photoShapes'

describe('photo shapes', () => {
  it('offers every shape the add-on draws', () => {
    expect(IMAGE_SHAPES.map(shape => shape.value)).toEqual([
      undefined,
      'circle',
      'rounded',
      'squircle',
      'hexagon',
    ])
    expect(PERSON_SHAPES[0]).toEqual({ value: undefined, label: 'Circle' })
  })

  it('warns only for shapes older tablets cannot clip', () => {
    expect(shapeNote('hexagon')).toBeDefined()
    expect(shapeNote('squircle')).toBeDefined()
    expect(shapeNote('circle')).toBeUndefined()
    expect(shapeNote(undefined)).toBeUndefined()
  })

  it('previews each shape with a clip path', () => {
    expect(shapeClipPath('hexagon')).toContain('polygon')
    expect(shapeClipPath(undefined)).toBeUndefined()
  })
})
